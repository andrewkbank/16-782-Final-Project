[CmdletBinding()]
param([switch] $DryRun)
$ErrorActionPreference = 'Stop'
$project = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$root = (Resolve-Path (Join-Path $project 'matches')).Path
$rootPrefix = $root.TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
$moves = @()
foreach ($file in Get-ChildItem -LiteralPath $root -File -Filter '*.bc26') {
    $name = $file.BaseName
    $group = if ($name -match '^concavity-(.+)-on-') { "20-concavity/$($Matches[1])" }
        elseif ($name -match '^traffic-(.+)-on-') { "30-traffic/$($Matches[1])" }
        elseif ($name -match '^suite-(pathplanner|classicbug2|rtaa|lrta)-') { "40-path-suite/$($Matches[1])" }
        elseif ($name -match '^(lrta-intrinsics|lrta-optimized)-(lrta|lrtabench)-on-') { "50-lrta-development/$($Matches[1])/$($Matches[2])" }
        elseif ($name -match '^(lrta|lrtabench)-vs-') { "50-lrta-development/baseline/$($Matches[1])" }
        elseif ($name -match '^(lrta-.+)-on-') { "50-lrta-development/$($Matches[1])" }
        elseif ($name -match '^rtaa-bench-(e\d+)-on-') { "60-rtaa-development/expansion-$($Matches[1])" }
        elseif ($name -match '^rtaa-') { '60-rtaa-development/experiments' }
        elseif ($name -match '-vs-') { '70-reference' }
        else { '90-other' }
    $destination = [IO.Path]::GetFullPath((Join-Path (Join-Path $root $group) $file.Name))
    $version = 1
    while (Test-Path -LiteralPath $destination) {
        $version++
        $destination = [IO.Path]::GetFullPath((Join-Path (Join-Path $root $group) ("{0}--run-{1:D3}.bc26" -f $file.BaseName,$version)))
    }
    # Both endpoints are verified before any move. Never overwrite an existing replay.
    if (-not $file.FullName.StartsWith($rootPrefix, [StringComparison]::OrdinalIgnoreCase) -or
        -not $destination.StartsWith($rootPrefix, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Replay path escaped the matches directory.'
    }
    $moves += [pscustomobject]@{ Source=$file.FullName; Destination=$destination; Group=$group }
}
if ($DryRun) { $moves | Group-Object Group | Select-Object Count,Name; return }
$manifest = Join-Path $project 'reports/replay-relocations.json'
$history = @()
if (Test-Path -LiteralPath $manifest) { $history = @(Get-Content -Raw -LiteralPath $manifest | ConvertFrom-Json) }
foreach ($move in $moves) {
    $hash = (Get-FileHash -LiteralPath $move.Source -Algorithm SHA256).Hash
    New-Item -ItemType Directory -Force -Path (Split-Path $move.Destination -Parent) | Out-Null
    Move-Item -LiteralPath $move.Source -Destination $move.Destination
    if ((Get-FileHash -LiteralPath $move.Destination -Algorithm SHA256).Hash -ne $hash) { throw 'Replay hash changed during move.' }
    $relOrig = $move.Source.Substring($project.TrimEnd('\', '/').Length + 1).Replace('\','/')
    $relDest = $move.Destination.Substring($project.TrimEnd('\', '/').Length + 1).Replace('\','/')
    $history += [pscustomobject]@{ OriginalPath=$relOrig; ReplayPath=$relDest; SHA256=$hash }
    # Persist each completed move so an interrupted run retains its relocation history.
    ConvertTo-Json -InputObject $history -Depth 4 | Set-Content -LiteralPath $manifest -Encoding utf8
}
$projPrefixLen = $project.TrimEnd('\', '/').Length + 1
$catalog = @(Get-ChildItem -LiteralPath $root -Recurse -File -Filter '*.bc26' | Sort-Object FullName | ForEach-Object {
    [pscustomobject]@{ ReplayPath=$_.FullName.Substring($projPrefixLen).Replace('\','/'); Bytes=$_.Length }
})
ConvertTo-Json -InputObject $catalog -Depth 3 | Set-Content -LiteralPath (Join-Path $project 'reports/replay-catalog.json') -Encoding utf8
$lines = @('# Replay library', '', 'Open a .bc26 file with the Battlecode client. Enable indicator dots/lines and select the team-A baby for heuristic debug text.', '',
    '## Start here: LRTA heuristic debugging', '',
    '- `01-lrta-heuristics/escape/Concave03_CombBays40/`: small comb, one fixed-goal rat.',
    '- `01-lrta-heuristics/escape/Concave06_CombBays56/`: large comb, including the second-bay detour.',
    '- `01-lrta-heuristics/fixed-schedule/`: all eight original comb maps, goals change every 200 rounds.',
    '- In each folder: `01-full.bc26` shows every tile; `02-updates.bc26` shows only heuristic increases; `00-control.bc26` verifies identical behavior without drawing.',
    '- Color legend and exact semantics: `../reports/heuristics/README.md`.', '',
    '## Existing experiments', '',
    '- `20-concavity/`: concave escape and exploration, grouped by bot.',
    '- `30-traffic/`: corridor traffic, grouped by bot and traffic pattern.',
    '- `40-path-suite/`: original suite, grouped by planner.',
    '- `50-lrta-development/` and `60-rtaa-development/`: historical optimization/expansion experiments.',
    '- `70-reference/`: standard and counterexample matches.', '',
    'The pre-existing `rtaa-expansion-sweep/` directory remains in place with its original structure.', '',
    'Original filenames are preserved. `../reports/replay-relocations.json` maps old paths to new paths and records verified SHA-256 hashes.',
    'If an older benchmark creates new files at the top level, rerun `tools/organize_replays.ps1`. No replay is deleted or overwritten.', '', '## All replays', '')
foreach ($r in $catalog) {
    $relative = $r.ReplayPath.Substring('matches/'.Length)
    $lines += "- [$relative]($relative)"
}
$lines | Set-Content -LiteralPath (Join-Path $root 'README.md') -Encoding utf8
Write-Host "Moved $($moves.Count) replays with verified hashes. Indexed $($catalog.Count) replays."
