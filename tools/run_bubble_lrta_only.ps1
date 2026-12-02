# Run from the root of 16-782-Final-Project on the bubble branch.
# No original planner, hybrid, or Bubble RTAA* code is changed.
[CmdletBinding()]
param(
    [switch]$FullNavigation,
    [switch]$FullSwarm,
    [switch]$SwarmSmoke,
    [switch]$PlotOnly,
    [int]$Workers = 2
)
$ErrorActionPreference = 'Stop'
if ($Workers -lt 1 -or $Workers -gt 12) { throw 'Workers must be between 1 and 12.' }
if (-not (Test-Path 'src/bubble/VisitBubble.java')) { throw 'Run from the root of the bubble-heuristic-rtaa-lrta branch.' }
if (-not (Test-Path 'tools/benchmark_tuning.mjs')) { throw 'Missing the comparison toolkit; run its installer first.' }

# No mode selected: repeat the small LRTA-only navigation benchmark.
$SmallNavigation = -not ($FullNavigation -or $FullSwarm -or $SwarmSmoke -or $PlotOnly)
if (-not $PlotOnly) {
    & .\gradlew.bat test
    if ($LASTEXITCODE -ne 0) { throw 'Gradle tests failed.' }
    $version = (Get-Content engine_version.txt).Trim()
    $jar = "build/battlecode26-java-$version.jar"
    if (-not (Test-Path $jar)) {
        $caches = @(
            (Join-Path $env:USERPROFILE ".gradle/caches/modules-2/files-2.1/org.battlecode/battlecode26-java/$version"),
            ".gradle-cache/caches/modules-2/files-2.1/org.battlecode/battlecode26-java/$version"
        )
        foreach ($cache in $caches) {
            if (Test-Path $cache) {
                $candidate = Get-ChildItem $cache -Recurse -Filter '*.jar' | Select-Object -First 1
                if ($candidate) { Copy-Item $candidate.FullName $jar; break }
            }
        }
    }
    if (-not (Test-Path $jar)) { throw "Cannot find $jar; download dependencies with Gradle first." }
}

if ($SmallNavigation -or $FullNavigation) {
    $suites = if ($FullNavigation) {
        'holdout-gen,concave,traffic-opposed8,ma-opposed12,official-single,obstructions'
    } else { 'concave,traffic-opposed8' }
    Write-Host "Running ONLY bubble LSS-LRTA* navigation: $suites"
    & node tools/benchmark_tuning.mjs --tag bubblelrta --planner bubblelrta --suites $suites `
        --workers $Workers --out analysis/bubble-comparison/bubblelrta
    if ($LASTEXITCODE -ne 0) { throw 'Bubble LRTA navigation benchmark failed.' }
}

if ($SwarmSmoke) {
    Write-Host 'Running a 2-map bubble LRTA-only cheese-delivery smoke test.'
    & node tools/benchmark_bubble_swarm_lrta_only.mjs --tag bubblelrta-smoke --limit 2 --workers $Workers --resume
    if ($LASTEXITCODE -ne 0) { throw 'Bubble LRTA swarm smoke test failed.' }
}

if ($FullSwarm) {
    if (-not (Test-Path 'analysis/cheese-fetch-swarm-all/summary.json')) {
        Write-Host 'Archived per-map Hybrid vs BugNav source data is not local.'
        Write-Host 'Reproducing the original 129-match BugNav/Hybrid cheese baseline for the head-to-head graph.'
        & node tools/benchmark_cheesefetch_swarm_all.mjs
        if ($LASTEXITCODE -ne 0) { throw 'Original BugNav/Hybrid swarm benchmark failed.' }
    }
    Write-Host 'Running ONLY bubble LSS-LRTA* for 43 official maps (43 head-to-head + 43 mirror matches).'
    & node tools/benchmark_bubble_swarm_lrta_only.mjs --tag bubblelrta --workers $Workers --resume
    if ($LASTEXITCODE -ne 0) { throw 'Bubble LRTA swarm benchmark failed.' }
}

if (-not $SwarmSmoke -or $SmallNavigation -or $FullNavigation -or $FullSwarm -or $PlotOnly) {
    & python tools/plot_bubble_lrta_only.py
    if ($LASTEXITCODE -ne 0) { throw 'Chart generation failed. Install matplotlib: python -m pip install matplotlib' }
    Write-Host 'Charts written to reports/bubble-lrta-comparison/'
}
