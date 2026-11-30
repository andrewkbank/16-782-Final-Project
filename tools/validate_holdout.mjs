#!/usr/bin/env node
/**
 * Evaluates top candidate switching policies (V9_ProposalTieBreak and V10_AntiThrash)
 * across ALL held-out and full suites:
 *   holdout-gen (32 unseen maps), multiagent (24 matches), path-full (40 maps),
 *   traffic-full (20 matches), concave (8 escapes), obstructions (trap + kingdiag).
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

const candidates = [
  {
    name: 'holdout-V9_ProposalTieBreak',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '2', MAX_LOCK_RECOVERIES: '0', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      USE_PROPOSAL_SIDE: '1', REQUIRE_PROGRESS_HANDBACK: 'false',
    },
  },
  {
    name: 'holdout-V10_AntiThrash',
    params: {
      TREAT_KING_AS_WALL: 'true', LRTA_BAILOUT_REVISITS: '3', MAX_LOCK_RECOVERIES: '3', COUNT_ROBOT_LOCK: 'false',
      ROBOT_BLOCK_PATIENCE: '1', ROBOT_MIN_RECOVERY: '2', CLEAR_MOVES_REQUIRED: '2',
      USE_PROPOSAL_SIDE: '1', REQUIRE_PROGRESS_HANDBACK: 'true',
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

try {
  for (const c of candidates) {
    console.log(`\n========================================\nValidating ${c.name} on FULL + HOLDOUT suites\n========================================`);
    fs.writeFileSync(hybridFile, patchSource(originalSource, c.params), 'utf8');
    compileAll();
    execFileSync(process.execPath, [
      'tools/benchmark_tuning.mjs',
      '--tag', c.name,
      '--planner', 'hybrid',
      '--suites', 'holdout-gen,multiagent,path-full,traffic-full,concave,obstructions',
      '--workers', '6',
    ], { stdio: 'inherit' });
  }
} finally {
  fs.writeFileSync(hybridFile, originalSource, 'utf8');
  compileAll();
}
