#!/usr/bin/env node
/**
 * Runs the FINAL uncapped progressive-spawning cheese-fetching benchmark
 * across ALL 43 official Battlecode 2026 maps:
 *   - 43 BugNav mirror matches
 *   - 43 Hybrid mirror matches
 *   - 43 Head-to-Head matches (Hybrid Team A vs BugNav Team B)
 * Total: 129 matches (indicators off for speed, 6 parallel workers).
 */
import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';

const WORKERS = 6;
const MAPS = fs.readFileSync('maps/official-suite-maps.txt', 'utf8')
  .split(/\r?\n/).map(s => s.trim()).filter(Boolean);

const engineVersion = fs.readFileSync('engine_version.txt', 'utf8').trim();
const engineJar = path.resolve(`build/battlecode26-java-${engineVersion}.jar`);
const classesDir = path.resolve('build/classes');
const sep = process.platform === 'win32' ? ';' : ':';
const cpEngine = `${classesDir}${sep}${engineJar}`;
const outRoot = path.resolve('analysis/cheese-fetch-swarm-all');
const tmpDir = path.resolve('build/tmp-swarm-all');
fs.mkdirSync(outRoot, { recursive: true });
fs.mkdirSync(tmpDir, { recursive: true });

const commonJvm = [
  '--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED',
  '--add-opens=java.base/jdk.internal.math=ALL-UNNAMED',
  '--add-opens=java.base/jdk.internal.util=ALL-UNNAMED',
  '--add-opens=java.base/jdk.internal.access=ALL-UNNAMED',
  '--add-opens=java.base/sun.security.action=ALL-UNNAMED',
  '-Dbc.server.wait-for-client=false', '-Dbc.server.websocket=false', '-Dbc.server.mode=headless',
  '-Dbc.server.map-path=maps', '-Dbc.server.robot-player-to-system-out=true', '-Dbc.server.debug=false',
  '-Dbc.engine.debug-methods=false', '-Dbc.engine.enable-profiler=false', '-Dbc.engine.show-indicators=false',
  '-Dbc.game.team-a.language=java', '-Dbc.game.team-b.language=java',
  `-Dbc.game.team-a.url=${classesDir}`, `-Dbc.game.team-b.url=${classesDir}`,
  '-Dbc.server.validate-maps=true', '-Dbc.server.alternate-order=false',
];

function runProcess(cmd, cmdArgs) {
  return new Promise((resolve, reject) => {
    const child = spawn(cmd, cmdArgs, { stdio: ['ignore', 'pipe', 'pipe'] });
    let out = '', err = '';
    child.stdout.on('data', d => { out += d.toString(); });
    child.stderr.on('data', d => { err += d.toString(); });
    child.on('error', reject);
    child.on('close', code => resolve({ code, out, err }));
  });
}

function parseStats(logText) {
  const teams = {
    A: { deliveries: 0, cheeseDelivered: 0, finalGlobalCheese: 0, ratsBuilt: 0, lastRound: 0 },
    B: { deliveries: 0, cheeseDelivered: 0, finalGlobalCheese: 0, ratsBuilt: 0, lastRound: 0 },
  };
  let exceptions = 0;
  for (const line of logText.split(/\r?\n/)) {
    if (/Exception|StackOverflowError|OutOfMemoryError/.test(line)) exceptions++;
    let m = line.match(/DELIVERY team=([AB]) planner=\w+ round=\d+ robot=\d+ amount=(\d+)/);
    if (m) {
      teams[m[1]].deliveries++;
      teams[m[1]].cheeseDelivered += Number(m[2]);
      continue;
    }
    m = line.match(/KING_STAT team=([AB]) planner=\w+ round=(\d+) global_cheese=(\d+) rats_built=(\d+)/);
    if (m) {
      const t = teams[m[1]];
      const rd = Number(m[2]);
      if (rd >= t.lastRound) {
        t.lastRound = rd;
        t.finalGlobalCheese = Number(m[3]);
        t.ratsBuilt = Number(m[4]);
      }
    }
  }
  return { teams, exceptions };
}

const jobs = [];
for (const map of MAPS) {
  jobs.push({ kind: 'mirror-bugnav', map, teamA: 'cheesefetchbugnav', teamB: 'cheesefetchbugnav' });
  jobs.push({ kind: 'mirror-hybrid', map, teamA: 'cheesefetchhybrid', teamB: 'cheesefetchhybrid' });
  jobs.push({ kind: 'h2h-HvB', map, teamA: 'cheesefetchhybrid', teamB: 'cheesefetchbugnav' });
}

async function runJob(job) {
  const replay = path.join(tmpDir, `${job.kind}-${job.map}.bc26`);
  const r = await runProcess('java', [
    ...commonJvm,
    `-Dbc.game.team-a=${job.teamA}`, `-Dbc.game.team-b=${job.teamB}`,
    `-Dbc.game.team-a.package=${job.teamA}`, `-Dbc.game.team-b.package=${job.teamB}`,
    `-Dbc.game.maps=${job.map}`, `-Dbc.server.save-file=${replay}`,
    '-cp', cpEngine, 'battlecode.server.Main', '-c=-',
  ]);
  try { fs.unlinkSync(replay); } catch {}
  if (r.code !== 0) throw new Error(`Engine failed (${job.kind}/${job.map}): ${r.err}`);
  const parsed = parseStats(r.out + '\n' + r.err);
  if (parsed.exceptions > 0) throw new Error(`Exceptions (${parsed.exceptions}) on ${job.kind}/${job.map}`);
  return { ...job, ...parsed };
}

async function main() {
  const t0 = Date.now();
  console.log(`Running ${jobs.length} uncapped-swarm matches across ALL ${MAPS.length} official maps (workers=${WORKERS})...`);
  const results = new Array(jobs.length);
  let next = 0, done = 0;
  try {
    async function worker() {
      while (true) {
        const i = next++;
        if (i >= jobs.length) break;
        results[i] = await runJob(jobs[i]);
        done++;
        if (done % 10 === 0 || done === jobs.length) {
          console.log(`  [${done}/${jobs.length}] ${((Date.now() - t0) / 1000).toFixed(1)}s`);
        }
      }
    }
    await Promise.all(Array.from({ length: WORKERS }, () => worker()));
  } finally {
    try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch {}
  }

  fs.writeFileSync(path.join(outRoot, 'raw-results.json'), JSON.stringify(results, null, 2) + '\n');

  // Summarize Mirror + H2H
  let totMBug = 0, totMHyb = 0, totMRBug = 0, totMRHyb = 0, mHybWins = 0, mBugWins = 0, mTies = 0;
  let totHBug = 0, totHHyb = 0, totHRBug = 0, totHRHyb = 0, hHybWins = 0, hBugWins = 0, hTies = 0;
  const perMap = [];

  for (const map of MAPS) {
    const mb = results.find(r => r.kind === 'mirror-bugnav' && r.map === map);
    const mh = results.find(r => r.kind === 'mirror-hybrid' && r.map === map);
    const h2 = results.find(r => r.kind === 'h2h-HvB' && r.map === map);

    const mbCh = mb.teams.A.cheeseDelivered + mb.teams.B.cheeseDelivered;
    const mhCh = mh.teams.A.cheeseDelivered + mh.teams.B.cheeseDelivered;
    const mbR = mb.teams.A.ratsBuilt + mb.teams.B.ratsBuilt;
    const mhR = mh.teams.A.ratsBuilt + mh.teams.B.ratsBuilt;
    totMBug += mbCh; totMHyb += mhCh; totMRBug += mbR; totMRHyb += mhR;
    if (mhCh > mbCh) mHybWins++; else if (mbCh > mhCh) mBugWins++; else mTies++;

    const hhCh = h2.teams.A.cheeseDelivered;
    const hbCh = h2.teams.B.cheeseDelivered;
    const hhR = h2.teams.A.ratsBuilt;
    const hbR = h2.teams.B.ratsBuilt;
    totHHyb += hhCh; totHBug += hbCh; totHRHyb += hhR; totHRBug += hbR;
    if (hhCh > hbCh) hHybWins++; else if (hbCh > hhCh) hBugWins++; else hTies++;

    perMap.push({
      map: map.replace('Official_', ''),
      mirror_bug_cheese: mbCh, mirror_hyb_cheese: mhCh,
      mirror_bug_rats: mbR, mirror_hyb_rats: mhR,
      mirror_pct: mbCh > 0 ? (mhCh / mbCh - 1) * 100 : 0,
      h2h_hyb_cheese: hhCh, h2h_bug_cheese: hbCh,
      h2h_hyb_rats: hhR, h2h_bug_rats: hbR,
      h2h_pct: hbCh > 0 ? (hhCh / hbCh - 1) * 100 : 0,
    });
  }

  const summary = {
    maps: MAPS.length,
    total_matches: results.length,
    elapsed_sec: Number(((Date.now() - t0) / 1000).toFixed(1)),
    mirror: {
      bugnav_cheese: totMBug, hybrid_cheese: totMHyb,
      diff_pct: (totMHyb / totMBug - 1) * 100,
      bugnav_rats: totMRBug, hybrid_rats: totMRHyb,
      wins: { hybrid: mHybWins, bugnav: mBugWins, tie: mTies },
    },
    h2h: {
      hybrid_cheese: totHHyb, bugnav_cheese: totHBug,
      diff_pct: (totHHyb / totHBug - 1) * 100,
      hybrid_rats: totHRHyb, bugnav_rats: totHRBug,
      wins: { hybrid: hHybWins, bugnav: hBugWins, tie: hTies },
    },
    per_map: perMap,
  };
  fs.writeFileSync(path.join(outRoot, 'summary.json'), JSON.stringify(summary, null, 2) + '\n');

  console.log('\n=== FINAL UNCAPPED SWARM SUMMARY (ALL 43 OFFICIAL MAPS, 129 MATCHES) ===');
  console.log(`  MIRROR: BugNav=${totMBug} (${totMRBug} rats) | Hybrid=${totMHyb} (${totMRHyb} rats) | diff=${summary.mirror.diff_pct >= 0 ? '+' : ''}${summary.mirror.diff_pct.toFixed(2)}% | Map wins: Hybrid ${mHybWins} / BugNav ${mBugWins} / Tie ${mTies}`);
  console.log(`  H2H:    Hybrid=${totHHyb} (${totHRHyb} rats) | BugNav=${totHBug} (${totHRBug} rats) | diff=${summary.h2h.diff_pct >= 0 ? '+' : ''}${summary.h2h.diff_pct.toFixed(2)}% | Map wins: Hybrid ${hHybWins} / BugNav ${hBugWins} / Tie ${hTies}`);

  const byH2H = [...perMap].sort((a, b) => b.h2h_pct - a.h2h_pct);
  console.log('\n=== TOP 10 H2H HYBRID WINS ===');
  for (const m of byH2H.slice(0, 10)) {
    console.log(`  ${m.map.padEnd(26)} Hyb=${String(m.h2h_hyb_cheese).padStart(6)} (${m.h2h_hyb_rats}r) vs Bug=${String(m.h2h_bug_cheese).padStart(6)} (${m.h2h_bug_rats}r) | +${m.h2h_pct.toFixed(1)}%`);
  }
  console.log('\n=== TOP 10 H2H BUGNAV WINS ===');
  for (const m of byH2H.slice(-10).reverse()) {
    console.log(`  ${m.map.padEnd(26)} Hyb=${String(m.h2h_hyb_cheese).padStart(6)} (${m.h2h_hyb_rats}r) vs Bug=${String(m.h2h_bug_cheese).padStart(6)} (${m.h2h_bug_rats}r) | ${m.h2h_pct.toFixed(1)}%`);
  }
}

main().catch(err => { console.error(err); process.exit(1); });
