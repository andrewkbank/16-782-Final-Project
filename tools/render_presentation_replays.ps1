[CmdletBinding()]
param([switch] $SkipExisting)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
try {
    $jobs = @(
        # Part 1: Baseline BugNav operating like normal
        @{ Path = 'matches/00-presentation/01-baseline/01-bugnav-normal-BugNavTest.bc26'; TeamA = 'pathplanner'; TeamB = 'donothing'; Map = 'BugNavTest' },
        @{ Path = 'matches/00-presentation/01-baseline/02-bugnav-normal-PathSuite02_Rooms.bc26'; TeamA = 'pathplanner'; TeamB = 'donothing'; Map = 'PathSuite02_Rooms' },

        # Part 2: Shortcomings of BugNav (Multi-agent & Long-perimeter walls / Combs)
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/01-multiagent-platoon8-Traffic01_SingleLane.bc26'; TeamA = 'trafficbugnavplatoon8'; TeamB = 'donothing'; Map = 'Traffic01_SingleLane' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/02-multiagent-opposed8-Traffic01_SingleLane.bc26'; TeamA = 'trafficbugnavopposed8'; TeamB = 'trafficbugnavopposed8'; Map = 'Traffic01_SingleLane' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/03-multiagent-opposed8-Traffic02_PassingBays.bc26'; TeamA = 'trafficbugnavopposed8'; TeamB = 'trafficbugnavopposed8'; Map = 'Traffic02_PassingBays' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/04-comb-teeth-PathSuite04_Combs.bc26'; TeamA = 'pathplanner'; TeamB = 'donothing'; Map = 'PathSuite04_Combs' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/05-comb-teeth-PathSuite09_Combs.bc26'; TeamA = 'pathplanner'; TeamB = 'donothing'; Map = 'PathSuite09_Combs' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/06-comb-teeth-PathSuite24_Combs.bc26'; TeamA = 'pathplanner'; TeamB = 'donothing'; Map = 'PathSuite24_Combs' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/07-corridors-BugNavAdversarial.bc26'; TeamA = 'pathplanner'; TeamB = 'donothing'; Map = 'BugNavAdversarial' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/08-fixed-schedule-PathSuite04_Combs.bc26'; TeamA = 'bugnavbench'; TeamB = 'donothing'; Map = 'PathSuite04_Combs' },
        @{ Path = 'matches/00-presentation/02-bugnav-shortcomings/09-static-edge-trap-BugNavSingleAgentTrap.bc26'; TeamA = 'bugnavcounterexample'; TeamB = 'donothing'; Map = 'BugNavSingleAgentTrap' },

        # Part 3: RTAA* and LRTA* on the maps that give BugNav trouble
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/01-rtaa-comb-PathSuite04_Combs.bc26'; TeamA = 'rtaa'; TeamB = 'donothing'; Map = 'PathSuite04_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/02-lrta-comb-PathSuite04_Combs.bc26'; TeamA = 'lrta'; TeamB = 'donothing'; Map = 'PathSuite04_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/03-rtaa-comb-PathSuite09_Combs.bc26'; TeamA = 'rtaa'; TeamB = 'donothing'; Map = 'PathSuite09_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/04-lrta-comb-PathSuite09_Combs.bc26'; TeamA = 'lrta'; TeamB = 'donothing'; Map = 'PathSuite09_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/05-rtaa-comb-PathSuite24_Combs.bc26'; TeamA = 'rtaa'; TeamB = 'donothing'; Map = 'PathSuite24_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/06-lrta-comb-PathSuite24_Combs.bc26'; TeamA = 'lrta'; TeamB = 'donothing'; Map = 'PathSuite24_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/07-rtaa-corridors-BugNavAdversarial.bc26'; TeamA = 'rtaa'; TeamB = 'donothing'; Map = 'BugNavAdversarial' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/08-lrta-corridors-BugNavAdversarial.bc26'; TeamA = 'lrta'; TeamB = 'donothing'; Map = 'BugNavAdversarial' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/09-rtaa-fixed-schedule-PathSuite04_Combs.bc26'; TeamA = 'rtaabench'; TeamB = 'donothing'; Map = 'PathSuite04_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/10-lrta-fixed-schedule-PathSuite04_Combs.bc26'; TeamA = 'lrtabench'; TeamB = 'donothing'; Map = 'PathSuite04_Combs' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/11-rtaa-multiagent-platoon8-Traffic01_SingleLane.bc26'; TeamA = 'trafficrtaaplatoon8'; TeamB = 'donothing'; Map = 'Traffic01_SingleLane' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/12-lrta-multiagent-platoon8-Traffic01_SingleLane.bc26'; TeamA = 'trafficlrtaplatoon8'; TeamB = 'donothing'; Map = 'Traffic01_SingleLane' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/13-rtaa-multiagent-opposed8-Traffic01_SingleLane.bc26'; TeamA = 'trafficrtaaopposed8'; TeamB = 'trafficrtaaopposed8'; Map = 'Traffic01_SingleLane' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/14-lrta-multiagent-opposed8-Traffic01_SingleLane.bc26'; TeamA = 'trafficlrtaopposed8'; TeamB = 'trafficlrtaopposed8'; Map = 'Traffic01_SingleLane' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/15-rtaa-multiagent-opposed8-Traffic02_PassingBays.bc26'; TeamA = 'trafficrtaaopposed8'; TeamB = 'trafficrtaaopposed8'; Map = 'Traffic02_PassingBays' },
        @{ Path = 'matches/00-presentation/03-rtaa-lrta-on-bugnav-trouble-maps/16-lrta-multiagent-opposed8-Traffic02_PassingBays.bc26'; TeamA = 'trafficlrtaopposed8'; TeamB = 'trafficlrtaopposed8'; Map = 'Traffic02_PassingBays' },

        # Part 4: RTAA* and LRTA* on the trap maps to demonstrate their shortcomings
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/01-rtaa-trap-Concave01_WideU40.bc26'; TeamA = 'concavertaabench'; TeamB = 'donothing'; Map = 'Concave01_WideU40' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/02-lrta-trap-Concave01_WideU40.bc26'; TeamA = 'concavelrtabench'; TeamB = 'donothing'; Map = 'Concave01_WideU40' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/03-bugnav-reference-Concave01_WideU40.bc26'; TeamA = 'concavebugnavbench'; TeamB = 'donothing'; Map = 'Concave01_WideU40' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/04-rtaa-unsolved-trap-Concave04_WideU56.bc26'; TeamA = 'concavertaabench'; TeamB = 'donothing'; Map = 'Concave04_WideU56' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/05-lrta-slow-escape-Concave04_WideU56.bc26'; TeamA = 'concavelrtabench'; TeamB = 'donothing'; Map = 'Concave04_WideU56' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/06-rtaa-unsolved-trap-Concave05_Bottle56.bc26'; TeamA = 'concavertaabench'; TeamB = 'donothing'; Map = 'Concave05_Bottle56' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/07-lrta-slow-escape-Concave05_Bottle56.bc26'; TeamA = 'concavelrtabench'; TeamB = 'donothing'; Map = 'Concave05_Bottle56' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/08-rtaa-comb-trap-Concave06_CombBays56.bc26'; TeamA = 'concavertaabench'; TeamB = 'donothing'; Map = 'Concave06_CombBays56' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/09-lrta-second-bay-detour-Concave06_CombBays56.bc26'; TeamA = 'concavelrtabench'; TeamB = 'donothing'; Map = 'Concave06_CombBays56' },
        @{ Path = 'matches/00-presentation/04-rtaa-lrta-shortcomings-trap-maps/10-bugnav-reference-Concave06_CombBays56.bc26'; TeamA = 'concavebugnavbench'; TeamB = 'donothing'; Map = 'Concave06_CombBays56' }
    )

    $total = $jobs.Count
    $index = 0
    foreach ($job in $jobs) {
        $index++
        $replay = $job.Path
        $dir = Split-Path $replay -Parent
        New-Item -ItemType Directory -Force -Path $dir | Out-Null
        if ($SkipExisting -and (Test-Path -LiteralPath $replay)) {
            Write-Host ("[{0:D2}/{1:D2}] Skipping existing {2}" -f $index, $total, $replay)
            continue
        }
        $slug = [IO.Path]::GetFileNameWithoutExtension($replay)
        $analysisOut = "analysis/presentation/$slug"
        Write-Host ("[{0:D2}/{1:D2}] Rendering {2} ({3} vs {4} on {5})" -f $index, $total, $replay, $job.TeamA, $job.TeamB, $job.Map)
        & .\gradlew.bat --offline benchmarkPaths `
            "-PteamA=$($job.TeamA)" `
            "-PteamB=$($job.TeamB)" `
            "-Pmaps=$($job.Map)" `
            "-PanalysisMap=$($job.Map)" `
            -PshowIndicators=true `
            -PoutputVerbose=false `
            "-Preplay=$replay" `
            "-PanalysisReplay=$replay" `
            "-PanalysisOutput=$analysisOut"
        if ($LASTEXITCODE -ne 0) {
            throw "Failed rendering $replay"
        }
    }
    & .\tools\organize_replays.ps1
} finally {
    Pop-Location
}
