#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';

const hybridFile = path.resolve('src/hybrid/HybridNavigator.java');
const originalSource = fs.readFileSync(hybridFile, 'utf8');
const engineVersion = fs.readFileSync('engine_version.txt', 'utf8').trim();
const engineJar = path.resolve(`build/battlecode26-java-${engineVersion}.jar`);
const classesDir = path.resolve('build/classes');
const sep = process.platform === 'win32' ? ';' : ':';
const javac = 'C:\\Program Files\\Java\\jdk-21\\bin\\javac.exe';

const variants = [
  {
    name: 'V9_ProposalTieBreak',
    desc: 'V4 + LRTA* proposal tie-break in GuidedBugNav.chooseWallFollowSide',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      USE_PROPOSAL_SIDE: '1',
    },
  },
  {
    name: 'V10_AntiThrash',
    desc: 'V9 + lock after 3 geometric recoveries (not robot blocks), bailout on 3rd revisit, progress handback',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '3', MAX_LOCK_RECOVERIES: '3', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      USE_PROPOSAL_SIDE: '1', REQUIRE_PROGRESS_HANDBACK: 'true',
    },
  },
  {
    name: 'V11_ProposalAlways',
    desc: 'V10 + always prefer LRTA* proposal side when legal (USE_PROPOSAL_SIDE=2)',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '3', MAX_LOCK_RECOVERIES: '3', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      USE_PROPOSAL_SIDE: '2', REQUIRE_PROGRESS_HANDBACK: 'true',
    },
  },
  {
    name: 'V12_SmartObserve',
    desc: 'V11 + SEARCH_MODE=1 with continuous terrain observation (observe() on open turns)',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '3', MAX_LOCK_RECOVERIES: '3', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      USE_PROPOSAL_SIDE: '2', REQUIRE_PROGRESS_HANDBACK: 'true', SEARCH_MODE: '1',
    },
  },
];

function patchSource(src, params) {
  let out = src;
  for (const [k, v] of Object.entries(params)) {
    const re = new RegExp(`(static\\s+(?:int|boolean)\\s+${k}\\s*=\\s*)[^;]+(;)`);
    if (!re.test(out)) throw new Error(`Could not find parameter ${k}`);
    out = out.replace(re, `$1${v}$2`);
  }
  return out;
}

function compileAll() {
  execFileSync(javac, [
    '-cp', `${classesDir}${sep}${engineJar}`,
    '-d', classesDir,
    'src/lrta/LearningRealTimeAStar.java',
    'src/hybrid/HybridNavigator.java',
    'src/hybrid/GuidedBugNav.java',
  ], { stdio: 'inherit' });
}

const results = [];
try {
  for (const v of variants) {
    console.log(`\n========================================\nRunning ${v.name}: ${v.desc}\n========================================`);
    fs.writeFileSync(hybridFile, patchSource(originalSource, v.params), 'utf8');
    compileAll();
    execFileSync(process.execPath, [
      'tools/benchmark_tuning.mjs',
      '--tag', v.name,
      '--planner', 'hybrid',
      '--suites', 'dev',
      '--workers', '6',
    ], { stdio: 'inherit' });
    const summary = JSON.parse(fs.readFileSync(`analysis/hybrid-tuning/${v.name}/summary.json`, 'utf8'));
    results.push({ name: v.name, desc: v.desc, params: v.params, groups: summary.groups, peak_bc: summary.peak_bc });
  }
} finally {
  fs.writeFileSync(hybridFile, originalSource, 'utf8');
  compileAll();
}

fs.writeFileSync('analysis/hybrid-tuning/dev-sweep-round2-summary.json', JSON.stringify(results, null, 2) + '\n');
console.log('\n\n=== DEV SWEEP ROUND 2 COMPARISON TABLE ===');
console.log('Variant'.padEnd(23) + 'path-dev'.padEnd(18) + 'concave'.padEnd(10) + 'traf-op2'.padEnd(12) + 'traf-op8'.padEnd(12) + 'trap'.padEnd(6) + 'king'.padEnd(6) + 'bc/t(dev)');
for (const r of results) {
  const g = name => r.groups.find(x => x.group === name);
  const pd = g('path-dev'), cc = g('concave-escape'), t2 = g('traffic-opposed2'), t8 = g('traffic-opposed8'), tr = g('trap'), kd = g('kingdiag');
  console.log(
    r.name.padEnd(23) +
    `${pd.reached}/${pd.reachable} (${pd.stretch.toFixed(3)}x)`.padEnd(18) +
    `${cc.stretch.toFixed(3)}x`.padEnd(10) +
    `${t2.stretch.toFixed(3)}x/${t2.mean_makespan.toFixed(0)}`.padEnd(12) +
    `${t8.stretch.toFixed(3)}x/${t8.mean_makespan.toFixed(0)}`.padEnd(12) +
    `${tr.reached}/${tr.reachable}`.padEnd(6) +
    `${kd.reached}/${kd.reachable}`.padEnd(6) +
    `${Math.round(pd.active_bc_per_turn)}`
  );
}
