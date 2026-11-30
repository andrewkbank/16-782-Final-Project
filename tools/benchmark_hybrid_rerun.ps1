#Requires -Version 7.0
[CmdletBinding()]
param([switch] $Resume, [int] $Workers = 3,
    [string] $OutputRoot = 'analysis/hybrid-rerun-2026-11-21', [string] $ReportRoot = 'reports/hybrid-rerun-2026-11-21')
$Direct = $true
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
try {
    $env:GRADLE_USER_HOME = Join-Path $root '.gradle-cache'
    New-Item -ItemType Directory -Force -Path $OutputRoot | Out-Null
    $sourceTime = (Get-ChildItem src,test -Recurse -Filter '*.java' | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1).LastWriteTimeUtc
    $common = @()
    $classpath = ''
    if ($Direct) {
        & .\gradlew.bat --offline classes testClasses
        if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }
        $engineVersion = (Get-Content engine_version.txt).Trim()
        $engine = "build/battlecode26-java-$engineVersion.jar"
        if (-not (Test-Path $engine)) { throw "Direct runner requires $engine" }
        $classpath = "build/classes;$engine"
        $common = @(
            '--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED',
            '--add-opens=java.base/jdk.internal.math=ALL-UNNAMED',
            '--add-opens=java.base/jdk.internal.util=ALL-UNNAMED',
            '--add-opens=java.base/jdk.internal.access=ALL-UNNAMED',
            '--add-opens=java.base/sun.security.action=ALL-UNNAMED',
            '-Dbc.server.wait-for-client=false', '-Dbc.server.websocket=false', '-Dbc.server.mode=headless', '-Dbc.server.map-path=maps',
            '-Dbc.server.robot-player-to-system-out=true', '-Dbc.server.debug=false',
            '-Dbc.engine.debug-methods=false', '-Dbc.engine.enable-profiler=false', '-Dbc.engine.show-indicators=true',
            '-Dbc.game.team-a.language=java', '-Dbc.game.team-b.language=java',
            '-Dbc.game.team-a.url=build/classes', '-Dbc.game.team-b.url=build/classes',
            '-Dbc.server.validate-maps=true', '-Dbc.server.alternate-order=false'
        )
    }
    $jobs = @()
    foreach ($map in (Get-Content maps/path-suite-maps.txt)) {
        $jobs += [pscustomobject]@{ Group='suite'; Map=$map; Bot='hybridbench' }
    }
    foreach ($map in (Get-Content maps/concave-suite-maps.txt)) {
        $jobs += [pscustomobject]@{ Group='escape'; Map=$map; Bot='concavehybridbench' }
        $jobs += [pscustomobject]@{ Group='concave-fixed'; Map=$map; Bot='hybridbench' }
    }
    foreach ($map in (Get-Content maps/traffic-suite-maps.txt)) {
        foreach ($mode in @('solo', 'solob', 'platoon8', 'opposed2', 'opposed8')) {
            $jobs += [pscustomobject]@{ Group='traffic'; Map=$map; Bot="traffichybrid$mode" }
        }
    }
    $jobs += [pscustomobject]@{ Group='trap'; Map='BugNavSingleAgentTrap'; Bot='hybridcounterexample' }
    foreach ($scenario in @('king','kingdiagonal','wallgoal','kinggoal')) {
        $jobs += [pscustomobject]@{ Group='obstruction'; Map='BugNavSingleAgentTrap'; Bot="$($scenario)hybridrepro" }
    }
    foreach ($map in @('BugNavTest','BugNavAdversarial')) {
        $jobs += [pscustomobject]@{ Group='special-fixed'; Map=$map; Bot='hybridbench' }
    }
    $jobs | ConvertTo-Json | Set-Content "$OutputRoot/run-manifest.json"
    New-Item -ItemType Directory -Force -Path $ReportRoot, "$OutputRoot/replays" | Out-Null
    & java -cp "build/tests;$classpath" pathanalysis.ExportNavigationMaps "$ReportRoot/maps.json"
    if ($LASTEXITCODE -ne 0) { throw 'Map export failed.' }
    if ($Workers -gt 1 -and -not $Direct) { throw 'Multiple workers require -Direct.' }
    $total = $jobs.Count
    for ($n = 0; $n -lt $jobs.Count; $n++) { $jobs[$n] | Add-Member -NotePropertyName Index -NotePropertyValue ($n + 1) }
    # Separate engine processes read the same compiled classes and write distinct
    # logs/replays. No planner state is shared across matches.
    $jobs | ForEach-Object -Parallel {
        $ErrorActionPreference = 'Stop'
        $job = $_
        $i = $job.Index
        $total = $using:total
        $OutputRoot = $using:OutputRoot
        $Resume = $using:Resume
        $Direct = $using:Direct
        $sourceTime = $using:sourceTime
        Set-Location $using:root
        if ($Direct) { $common = $using:common; $classpath = $using:classpath }
        $destination = "$OutputRoot/$($job.Group)/$($job.Bot)/$($job.Map)"
        New-Item -ItemType Directory -Force -Path $destination | Out-Null
        $replay = "$OutputRoot/replays/$($job.Group)-$($job.Bot)-$($job.Map).bc26"
        $expectedRound = if ($job.Group -eq 'traffic') { 600 } else { 2000 }
        if ($Resume -and (Test-Path "$destination/path-summary.csv") -and (Test-Path "$destination/run.log") -and (Test-Path "$destination/path-trace.csv")) {
            $logTime = (Get-Item "$destination/run.log").LastWriteTimeUtc
            $mapTime = (Get-Item "maps/$($job.Map).map26").LastWriteTimeUtc
            $lastRound = [int]((Get-Content "$destination/path-trace.csv" -Tail 1).Split(',')[1])
            if ($logTime -gt $sourceTime -and $logTime -gt $mapTime -and $lastRound -ge $expectedRound `
                    -and (Get-Item "$destination/path-trace.csv").LastWriteTimeUtc -gt $sourceTime `
                    -and (Select-String -Path "$destination/run.log" -Pattern 'Per-round trace:' -Quiet) `
                    -and -not (Select-String -Path "$destination/run.log" -Pattern 'Exception|timed out|StackOverflowError|OutOfMemoryError' -Quiet)) {
                Write-Output "[$i/$total] Already complete: $($job.Bot) / $($job.Map)"
                return
            }
        }
        Write-Output "[$i/$total] $($job.Group): $($job.Bot) / $($job.Map)"
        if ($Direct) {
            $arguments = $common + @("-Dbc.game.team-a=$($job.Bot)", "-Dbc.game.team-b=$($job.Bot)",
                "-Dbc.game.team-a.package=$($job.Bot)", "-Dbc.game.team-b.package=$($job.Bot)",
                "-Dbc.game.maps=$($job.Map)", "-Dbc.server.save-file=$replay", '-cp', $classpath, 'battlecode.server.Main', '-c=-')
            & java @arguments *> "$destination/run.log"
            if ($LASTEXITCODE -ne 0) { throw "Engine failed: $destination/run.log" }
            & java -cp "build/tests;$classpath" pathanalysis.PathPerformanceAnalyzer $replay maps $job.Map $destination *>> "$destination/run.log"
        } else {
            & .\gradlew.bat --offline benchmarkPaths "-PteamA=$($job.Bot)" "-PteamB=$($job.Bot)" `
                "-Pmaps=$($job.Map)" "-PanalysisMap=$($job.Map)" "-PanalysisOutput=$destination" `
                "-Preplay=$replay" "-PanalysisReplay=$replay" -PoutputVerbose=true *> "$destination/run.log"
        }
        if ($LASTEXITCODE -ne 0) { throw "Benchmark failed: $destination/run.log" }
        if (Select-String -Path "$destination/run.log" -Pattern 'Exception|Illegal action|Unexpected exception|timed out|StackOverflowError|OutOfMemoryError' -Quiet) {
            throw "Bot exception: $destination/run.log"
        }
        $lastRound = [int]((Get-Content "$destination/path-trace.csv" -Tail 1).Split(',')[1])
        if ($lastRound -lt $expectedRound) { throw "Incomplete replay: $destination" }
        if (Import-Csv "$destination/path-trace.csv" | Where-Object { [int]$_.bytecodes_used -ge 17500 }) {
            throw "Bytecode limit reached: $destination"
        }
    } -ThrottleLimit $Workers
    & node tools/analyze_hybrid_rerun.mjs $OutputRoot $ReportRoot
    if ($LASTEXITCODE -ne 0) { throw 'Hybrid analysis failed.' }
} finally { Pop-Location }
