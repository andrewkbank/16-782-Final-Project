<#
.SYNOPSIS
  Interactive live classroom demo launcher for BugNav vs. LRTA* vs. Hybrid.
  Lets you pick a curated presentation preset or any custom bots + map,
  runs the match live with full indicators, prints the scoreboard, saves
  the .bc26 replay to matches/live-demo/, and opens the Battlecode client.
.EXAMPLE
  .\tools\live_demo.ps1
  .\tools\live_demo.ps1 -Preset 1 -OpenClient
  .\tools\live_demo.ps1 -TeamA cheesefetchhybrid -TeamB cheesefetchbugnav -Map Official_pipes -OpenClient
#>
[CmdletBinding()]
param(
    [int] $Preset = 0,
    [string] $TeamA = '',
    [string] $TeamB = '',
    [string] $Map = '',
    [switch] $OpenClient
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
try {
    $ver = (Get-Content 'engine_version.txt').Trim()
    $cp = "build/classes;build/battlecode26-java-$ver.jar"
    $outDir = Join-Path $root 'matches/live-demo'
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null

    $presets = @(
        [pscustomobject]@{ Id=1; Title='Flagship Classroom Showcase: 8v8 on Demo_Showcase (Hybrid A vs BugNav B)'; A='cheesefetchdemohybrid'; B='cheesefetchdemobugnav'; Map='Demo_Showcase'; Desc='Compact 30x26 map, 8v8 rats, no king mines; Hybrid delivers 3.6x more cheese and starves BugNav''s Rat King by KO (round 1730, ~9s live).' },
        [pscustomobject]@{ Id=2; Title='Uncapped Swarm Race: Official_cheesebottles (Hybrid A vs BugNav B)'; A='cheesefetchhybrid'; B='cheesefetchbugnav'; Map='Official_cheesebottles'; Desc='Full Battlecode swarm snowball (100+ rats); Hybrid wins by ~38%.' },
        [pscustomobject]@{ Id=3; Title='Maze Dead-End Race: Official_minimaze (Hybrid A vs BugNav B)'; A='cheesefetchhybrid'; B='cheesefetchbugnav'; Map='Official_minimaze'; Desc='1-wide dead-end corridors trap BugNav; Hybrid wins by ~51%.' },
        [pscustomobject]@{ Id=4; Title='1-Wide Choke Stress: 6v6 Opposing on CK03_TripleChoke1Wide (Hybrid vs Hybrid)'; A='mahybridopposed12'; B='mahybridopposed12'; Map='CK03_TripleChoke1Wide'; Desc='Three 1-wide chokes in series; Hybrid 1.66x / 64 rds vs BugNav 3.70x / 105 rds.' },
        [pscustomobject]@{ Id=5; Title='Why Not Pure LRTA*? Giant U-Trap on Concave04_WideU56 (Hybrid vs LRTA*)'; A='concavehybridbench'; B='concavelrtabench'; Map='Concave04_WideU56'; Desc='Hybrid escapes in 102 steps (matches BugNav) while pure LRTA* takes 1,547 steps.' },
        [pscustomobject]@{ Id=6; Title='Why Not Pure BugNav? Boundary Trap on BugNavSingleAgentTrap (Hybrid vs BugNav)'; A='hybridcounterexample'; B='bugnavcounterexample'; Map='BugNavSingleAgentTrap'; Desc='Hybrid solves in 3 optimal steps while BugNav stalls forever (0/1).' }
    )

    if (-not $TeamA -or -not $TeamB -or -not $Map) {
        if ($Preset -eq 0) {
            Write-Host "`n============================================================" -ForegroundColor Cyan
            Write-Host "  16-782 Hybrid BugNav / LSS-LRTA* Live Demo Launcher" -ForegroundColor Cyan
            Write-Host "============================================================`n" -ForegroundColor Cyan
            foreach ($p in $presets) {
                Write-Host "  [$($p.Id)] $($p.Title)" -ForegroundColor Yellow
                Write-Host "      $($p.Desc)" -ForegroundColor Gray
            }
            Write-Host "  [7] Custom Match (pick any Team A, Team B, and Map)`n" -ForegroundColor Green
            $choice = Read-Host 'Select a demo [1-7]'
            if ($choice -match '^[1-6]$') {
                $Preset = [int]$choice
            } elseif ($choice -eq '7') {
                Write-Host "`nAvailable demo bots:" -ForegroundColor Cyan
                Write-Host "  Demo 8v8:     cheesefetchdemohybrid, cheesefetchdemobugnav"
                Write-Host "  Cheese Swarm: cheesefetchhybrid, cheesefetchbugnav"
                Write-Host "  Path Bench:   hybridbench, bugnavbench, lrtabench"
                Write-Host "  Concave:      concavehybridbench, concavebugnavbench, concavelrtabench"
                Write-Host "  Multi-Agent:  mahybridopposed12, mabugnavopposed12, malrtaopposed12 (also solo, platoon6, opposed4)"
                Write-Host "  Traps:        hybridcounterexample, bugnavcounterexample, kingdiagonalhybridrepro"
                $TeamA = (Read-Host "`nTeam A bot [default: cheesefetchdemohybrid]").Trim()
                if (-not $TeamA) { $TeamA = 'cheesefetchdemohybrid' }
                $TeamB = (Read-Host "Team B bot [default: cheesefetchdemobugnav]").Trim()
                if (-not $TeamB) { $TeamB = 'cheesefetchdemobugnav' }
                Write-Host "`nExample maps: Demo_Showcase, Official_cheesebottles, Official_minimaze, Official_pipes, Official_TheHeist, CK03_TripleChoke1Wide, Concave04_WideU56" -ForegroundColor Gray
                $Map = (Read-Host "Map name [default: Demo_Showcase]").Trim()
                if (-not $Map) { $Map = 'Demo_Showcase' }
            } else {
                throw "Invalid selection: $choice"
            }
        }
        if ($Preset -ge 1 -and $Preset -le $presets.Count) {
            $sel = $presets[$Preset - 1]
            $TeamA = $sel.A; $TeamB = $sel.B; $Map = $sel.Map
        }
    }

    $stamp = Get-Date -Format 'HHmmss'
    $replay = Join-Path $outDir "${TeamA}-vs-${TeamB}-on-${Map}-${stamp}.bc26"
    Write-Host "`nRunning LIVE match: $TeamA (Team A) vs $TeamB (Team B) on $Map ..." -ForegroundColor Cyan
    $sw = [Diagnostics.Stopwatch]::StartNew()

    $args = @(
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
        "-Dbc.game.team-a=$TeamA", "-Dbc.game.team-b=$TeamB",
        "-Dbc.game.team-a.package=$TeamA", "-Dbc.game.team-b.package=$TeamB",
        "-Dbc.game.maps=$Map", "-Dbc.server.save-file=$replay",
        '-cp', $cp, 'battlecode.server.Main', '-c=-'
    )

    $output = & java @args 2>&1
    $sw.Stop()
    if ($LASTEXITCODE -ne 0) {
        $output | Select-Object -Last 30 | Write-Host -ForegroundColor Red
        throw 'Engine failed.'
    }

    Write-Host "Match finished in $([math]::Round($sw.Elapsed.TotalSeconds, 1))s!" -ForegroundColor Green

    # Print cheese-fetching scoreboard if applicable
    $delA = @($output | Select-String 'DELIVERY team=A .* amount=(\d+)' | ForEach-Object { [int]$_.Matches[0].Groups[1].Value })
    $delB = @($output | Select-String 'DELIVERY team=B .* amount=(\d+)' | ForEach-Object { [int]$_.Matches[0].Groups[1].Value })
    if ($delA.Count -gt 0 -or $delB.Count -gt 0) {
        $sumA = ($delA | Measure-Object -Sum).Sum
        $sumB = ($delB | Measure-Object -Sum).Sum
        $kingA = ($output | Select-String 'KING_STAT team=A .* rats_built=(\d+)' | Select-Object -Last 1)
        $kingB = ($output | Select-String 'KING_STAT team=B .* rats_built=(\d+)' | Select-Object -Last 1)
        $ratsA = if ($kingA) { $kingA.Matches[0].Groups[1].Value } else { '?' }
        $ratsB = if ($kingB) { $kingB.Matches[0].Groups[1].Value } else { '?' }
        Write-Host "`n--- LIVE SCOREBOARD ---" -ForegroundColor Yellow
        Write-Host ("  Team A ({0}): {1} cheese delivered | {2} trips | {3} rats built" -f $TeamA, $sumA, $delA.Count, $ratsA) -ForegroundColor Cyan
        Write-Host ("  Team B ({0}): {1} cheese delivered | {2} trips | {3} rats built" -f $TeamB, $sumB, $delB.Count, $ratsB) -ForegroundColor Magenta
    }

    Write-Host "`nReplay saved to:" -ForegroundColor Green
    Write-Host "  $replay" -ForegroundColor White
    try { Set-Clipboard -Value $replay; Write-Host '  (Path copied to clipboard!)' -ForegroundColor Gray } catch {}

    Write-Host "`nIndicator Legend:" -ForegroundColor Cyan
    Write-Host "  Cyan line  = Foraging (BugNav) | Gold line = Returning cheese (BugNav)"
    Write-Host "  Orange line = Active LRTA* Recovery (check robot string for LRTA:<reason>)"

    if ($OpenClient -or (-not $PSBoundParameters.ContainsKey('OpenClient') -and (Read-Host "`nLaunch Battlecode client now? [Y/n]") -notmatch '^[nN]')) {
        $clientExe = Join-Path $root 'client/battlecode-client.exe'
        if (Test-Path $clientExe) {
            Start-Process -FilePath $clientExe
        } else {
            Write-Warning "Battlecode client not found at $clientExe"
        }
    }
} finally {
    Pop-Location
}
