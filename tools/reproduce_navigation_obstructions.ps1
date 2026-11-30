[CmdletBinding()]
param([string[]] $Scenarios = @('king', 'kingdiagonal', 'wallgoal', 'kinggoal'))
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
try {
    $env:GRADLE_USER_HOME = Join-Path $root '.gradle-cache'
    & .\gradlew.bat --offline classes testClasses
    if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }
    $engine = "build/battlecode26-java-$((Get-Content engine_version.txt).Trim()).jar"
    $classpath = "build/classes;$engine"
    $common = @(
        '--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED',
        '--add-opens=java.base/jdk.internal.math=ALL-UNNAMED',
        '--add-opens=java.base/jdk.internal.util=ALL-UNNAMED',
        '--add-opens=java.base/jdk.internal.access=ALL-UNNAMED',
        '--add-opens=java.base/sun.security.action=ALL-UNNAMED',
        '-Dbc.server.wait-for-client=false', '-Dbc.server.websocket=false', '-Dbc.server.mode=headless',
        '-Dbc.server.map-path=maps', '-Dbc.server.robot-player-to-system-out=true', '-Dbc.server.debug=false',
        '-Dbc.engine.debug-methods=false', '-Dbc.engine.enable-profiler=false', '-Dbc.engine.show-indicators=true',
        '-Dbc.game.team-a.language=java', '-Dbc.game.team-b.language=java',
        '-Dbc.game.team-a.url=build/classes', '-Dbc.game.team-b.url=build/classes',
        '-Dbc.server.validate-maps=true', '-Dbc.server.alternate-order=false',
        '-Dbc.game.maps=BugNavSingleAgentTrap'
    )
    foreach ($scenario in $Scenarios) {
        foreach ($planner in @('hybrid', 'bugnav', 'lrta')) {
            $bot = "$scenario${planner}repro"
            $output = "analysis/navigation-obstructions/$bot"
            $replay = "matches/navigation-obstructions/$bot.bc26"
            New-Item -ItemType Directory -Force -Path $output, 'matches/navigation-obstructions' | Out-Null
            Write-Output "$scenario / $planner"
            $arguments = $common + @("-Dbc.game.team-a=$bot", "-Dbc.game.team-b=$bot",
                "-Dbc.game.team-a.package=$bot", "-Dbc.game.team-b.package=$bot", "-Dbc.server.save-file=$replay",
                '-cp', $classpath, 'battlecode.server.Main', '-c=-')
            & java @arguments *> "$output/run.log"
            if ($LASTEXITCODE -ne 0) { throw "Engine failed: $output" }
            & java -cp "build/tests;$classpath" pathanalysis.PathPerformanceAnalyzer $replay maps BugNavSingleAgentTrap $output *>> "$output/run.log"
            if ($LASTEXITCODE -ne 0) { throw "Analysis failed: $output" }
            if (Select-String "$output/run.log" -Pattern 'Exception|timed out|Illegal action|OutOfMemoryError' -Quiet) {
                throw "Invalid run: $output/run.log"
            }
            $trace = Import-Csv "$output/path-trace.csv"
            if ([int]$trace[-1].round -ne 2000) { throw "Incomplete replay: $output" }
            if ($trace | Where-Object { [int]$_.bytecodes_used -ge 17500 }) { throw "Bytecode limit: $output" }
            Import-Csv "$output/path-summary.csv" | Select-Object status,actual_steps,optimal_steps,finish_round
        }
    }
    & java -cp "build/tests;$classpath" pathanalysis.ObstructionGoalAudit reports/hybrid/episodes.csv reports/navigation-obstructions/goal-classification.csv
    if ($LASTEXITCODE -ne 0) { throw 'Goal audit failed.' }
    if ($Scenarios.Count -eq 4) {
        & node tools/analyze_navigation_obstructions.mjs
        if ($LASTEXITCODE -ne 0) { throw 'Reproduction assertions failed.' }
    }
} finally { Pop-Location }
