# PowerShell 7 preferred, run from project root after installing the extensions.
[CmdletBinding()]
param([switch]$FullNavigation,[switch]$FullSwarm,[string]$Tag='default',[int]$Workers=3)
$ErrorActionPreference='Stop'
if (-not (Test-Path src/bubble/VisitBubble.java)) { throw 'Run from the bubble-heuristic repository root.' }
& .\gradlew.bat test
if ($LASTEXITCODE -ne 0) { throw 'Java tests failed.' }
& node --check tools/benchmark_tuning.mjs
if ($LASTEXITCODE -ne 0) { throw 'Node runner failed syntax check.' }
$version=(Get-Content engine_version.txt).Trim()
$jar="build/battlecode26-java-$version.jar"
if (-not (Test-Path $jar)) {
    $possible=@(
        (Join-Path $env:USERPROFILE ".gradle/caches/modules-2/files-2.1/org.battlecode/battlecode26-java/$version"),
        ".gradle-cache/caches/modules-2/files-2.1/org.battlecode/battlecode26-java/$version"
    )
    foreach($dir in $possible) {
        if (Test-Path $dir) {
            $source=Get-ChildItem -Path $dir -Recurse -Filter '*.jar' | Select-Object -First 1
            if ($source) { Copy-Item $source.FullName $jar; break }
        }
    }
}
if (-not (Test-Path $jar)) {
    throw "Could not find $jar. Gradle resolves it in a cache: copy the engine JAR to that path before running the direct benchmark."
}
if ($FullNavigation) {
    $suites='holdout-gen,concave,traffic-opposed8,ma-opposed12,official-single,obstructions'
} else {
    # Fast, meaningful smoke test before committing to the complete suites.
    $suites='concave,traffic-opposed8'
}
foreach($planner in @('bubblertaa','bubblelrta')) {
    & node tools/benchmark_tuning.mjs --tag $planner --planner $planner --suites $suites `
        --workers $Workers --out "analysis/bubble-comparison/$planner"
    if ($LASTEXITCODE -ne 0) { throw "Benchmark failed: $planner" }
}
if ($FullSwarm) {
    if (-not (Test-Path analysis/cheese-fetch-swarm-all/summary.json)) {
        Write-Host 'Regenerating archived Hybrid-vs-BugNav 129-match baseline...'
        & node tools/benchmark_cheesefetch_swarm_all.mjs
        if ($LASTEXITCODE -ne 0) { throw 'Original swarm benchmark failed' }
    }
    & node tools/benchmark_bubble_swarm.mjs --tag $Tag --workers $Workers --resume
    if ($LASTEXITCODE -ne 0) { throw 'Bubble swarm benchmark failed' }
}
if ($Tag -ne 'default' -and (Test-Path "analysis/bubble-swarm/$Tag/summary.json")) {
    New-Item -ItemType Directory -Force analysis/bubble-swarm/default | Out-Null
    Copy-Item "analysis/bubble-swarm/$Tag/summary.json" analysis/bubble-swarm/default/summary.json
}
& python tools/plot_bubble_comparison.py
if ($LASTEXITCODE -ne 0) { throw 'Plot generation failed; install matplotlib with python -m pip install matplotlib' }
