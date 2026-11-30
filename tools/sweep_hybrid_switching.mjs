#!/usr/bin/env node
/**
 * Systematic sweep of HybridNavigator switching policies on the dev split.
 * Patches static config fields in src/hybrid/HybridNavigator.java, compiles
 * with javac (fast incremental compile), runs benchmark_tuning.mjs --suites dev,
 * and restores the original file in a finally block.
 */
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
    name: 'V1_KingAsWall',
    desc: 'Treat stationary Rat King as wall in GuidedBugNav',
    params: { TREAT_KING_AS_WALL: 'true' },
  },
  {
    name: 'V2_KingAndBailout',
    desc: 'V1 + LRTA* oscillation bailout (revisits >= 2 -> BugNav)',
    params: { TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2' },
  },
  {
    name: 'V3_NoLock_Bailout',
    desc: 'V2 + remove permanent LRTA* lock (MAX_LOCK_RECOVERIES=0)',
    params: { TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false' },
  },
  {
    name: 'V4_FastTraffic',
    desc: 'V3 + immediate baby-rat switch (patience=1), faster handback (robotMin=2, clear=2)',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
    },
  },
  {
    name: 'V5_TightRevisit',
    desc: 'V4 + tighter revisit trigger (2nd entry, REVISIT_TRIGGER=1) & STALL_PATIENCE=1',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      REVISIT_TRIGGER: '1', STALL_PATIENCE: '1',
    },
  },
  {
    name: 'V6_StagnationGuard',
    desc: 'V4 + LRTA* stagnation bailout (16 moves without bestDistance progress -> BugNav)',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      LRTA_MAX_NO_PROGRESS: '16',
    },
  },
  {
    name: 'V7_SmartSearch',
    desc: 'V6 + conditional background search (only when wall-following, blocked, or recovering)',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      LRTA_MAX_NO_PROGRESS: '16', SEARCH_MODE: '1',
    },
  },
  {
    name: 'V8_RecoverySearchOnly',
    desc: 'V6 + recovery-only search (SEARCH_MODE=2, minimal bytecode overhead)',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      LRTA_MAX_NO_PROGRESS: '16', SEARCH_MODE: '2',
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

function compileHybrid() {
  execFileSync(javac, [
    '-cp', `${classesDir}${sep}${engineJar}`,
    '-d', classesDir,
    'src/hybrid/HybridNavigator.java',
    'src/hybrid/GuidedBugNav.java',
  ], { stdio: 'inherit' });
}

const results = [];
try {
  for (const v of variants) {
    console.log(`\n========================================\nRunning ${v.name}: ${v.desc}\n========================================`);
    fs.writeFileSync(hybridFile, patchSource(originalSource, v.params), 'utf8');
    compileHybrid();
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
  compileHybrid();
}

fs.writeFileSync('analysis/hybrid-tuning/dev-sweep-summary.json', JSON.stringify(results, null, 2) + '\n');
console.log('\n\n=== DEV SWEEP COMPARISON TABLE ===');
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
