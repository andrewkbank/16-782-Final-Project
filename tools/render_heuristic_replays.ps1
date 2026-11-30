[CmdletBinding()]
param([string[]] $Maps = @(), [switch] $SkipExisting)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
try {
    if (-not $Maps.Count) {
        $Maps = @('Concave03_CombBays40', 'Concave06_CombBays56') +
            @(Get-ChildItem maps -Filter 'PathSuite*_Combs.map26' | Sort-Object Name | ForEach-Object BaseName)
    }
    foreach ($map in $Maps) {
        $escape = $map.StartsWith('Concave')
        $scenario = if ($escape) { 'escape' } else { 'fixed-schedule' }
        $prefix = if ($escape) { 'lrtaescape' } else { 'lrtadebug' }
        $directory = "matches/01-lrta-heuristics/$scenario/$map"
        New-Item -ItemType Directory -Force -Path $directory | Out-Null
        foreach ($view in @('control', 'full', 'updates')) {
            $number = switch ($view) { control { '00' } full { '01' } updates { '02' } }
            $replay = "$directory/$number-$view.bc26"
            if ($SkipExisting -and (Test-Path -LiteralPath $replay)) { continue }
            Write-Host "Rendering $map / $view"
            & .\gradlew.bat --offline benchmarkPaths "-PteamA=$prefix$view" "-PteamB=$prefix$view" `
                "-Pmaps=$map" "-PanalysisMap=$map" -Pdebug=true -PshowIndicators=true `
                "-Preplay=$replay" "-PanalysisReplay=$replay" "-PanalysisOutput=analysis/heuristics/$map/$view"
            if ($LASTEXITCODE -ne 0) { throw "Replay failed: $map / $view" }
        }
        & .\gradlew.bat --offline auditHeuristicReplays "-PanalysisMap=$map" `
            "-PheuristicReplayDir=$directory" "-PheuristicReportDir=reports/heuristics/$map"
        if ($LASTEXITCODE -ne 0) { throw "Replay audit failed: $map" }
    }
    & node tools/verify_heuristic_baselines.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Historical trajectory check failed.' }
    & .\tools\organize_replays.ps1
} finally { Pop-Location }
