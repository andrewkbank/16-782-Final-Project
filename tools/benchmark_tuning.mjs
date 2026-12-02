#!/usr/bin/env node
/**
 * Fast parallel benchmark & analysis runner for hybrid switching experiments.
 * Runs Battlecode engine + PathPerformanceAnalyzer directly across N workers.
 *
 * Usage:
 *   node tools/benchmark_tuning.mjs --tag baseline-hybrid --planner hybrid --suites dev
 *   node tools/benchmark_tuning.mjs --tag baseline-bugnav --planner bugnav --suites dev,holdout-gen,multiagent
 */
import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';

const args = process.argv.slice(2);
function arg(name, fallback) {
  const i = args.indexOf(`--${name}`);
  return i >= 0 && i + 1 < args.length ? args[i + 1] : fallback;
}

const tag = arg('tag', 'run');
const planner = arg('planner', 'hybrid'); // bugnav | lrta | hybrid
const suitesArg = arg('suites', 'dev').split(',').map(s => s.trim()).filter(Boolean);
const workers = Number(arg('workers', '6'));
const outRoot = path.resolve(arg('out', `analysis/hybrid-tuning/${tag}`));

const engineVersion = fs.readFileSync('engine_version.txt', 'utf8').trim();
const engineJar = path.resolve(`build/battlecode26-java-${engineVersion}.jar`);
const classesDir = path.resolve('build/classes');
const testsDir = path.resolve('build/tests');
const sep = process.platform === 'win32' ? ';' : ':';
const cpEngine = `${classesDir}${sep}${engineJar}`;
const cpAnalyze = `${testsDir}${sep}${cpEngine}`;

const commonJvm = [
  '--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED',
  '--add-opens=java.base/jdk.internal.math=ALL-UNNAMED',
  '--add-opens=java.base/jdk.internal.util=ALL-UNNAMED',
  '--add-opens=java.base/jdk.internal.access=ALL-UNNAMED',
  '--add-opens=java.base/sun.security.action=ALL-UNNAMED',
  '-Dbc.server.wait-for-client=false',
  '-Dbc.server.websocket=false',
  '-Dbc.server.mode=headless',
  '-Dbc.server.map-path=maps',
  '-Dbc.server.robot-player-to-system-out=false',
  '-Dbc.server.debug=false',
  '-Dbc.engine.debug-methods=false',
  '-Dbc.engine.enable-profiler=false',
  '-Dbc.engine.show-indicators=true',
  '-Dbc.game.team-a.language=java',
  '-Dbc.game.team-b.language=java',
  `-Dbc.game.team-a.url=${classesDir}`,
  `-Dbc.game.team-b.url=${classesDir}`,
  '-Dbc.server.validate-maps=true',
  '-Dbc.server.alternate-order=false',
];

function readManifest(file) {
  return fs.readFileSync(file, 'utf8').split(/\r?\n/).map(s => s.trim()).filter(s => s && !s.startsWith('#'));
}

function botFor(kind, p, mode = '') {
  if (kind === 'bench') return `${p}bench`;
  if (kind === 'concave') return p.startsWith('bubble') ? `concave${p}` : `concave${p}bench`;
  if (kind === 'traffic') return `traffic${p}${mode}`;
  if (kind === 'ma') return `ma${p}${mode}`;
  if (kind === 'trap') return `${p}counterexample`;
  if (kind === 'kingdiag') return `kingdiagonal${p}repro`;
  throw new Error(`Unknown kind: ${kind}`);
}

function buildJobs(suites, p) {
  const jobs = [];
  const pathMaps = readManifest('maps/path-suite-maps.txt');
  const concaveMaps = readManifest('maps/concave-suite-maps.txt');
  const trafficMaps = readManifest('maps/traffic-suite-maps.txt');
  const genMaps = readManifest('maps/generalization-suite-maps.txt');
  const maMaps = readManifest('maps/multiagent-suite-maps.txt');
  const officialMaps = readManifest('maps/official-suite-maps.txt');

  // Dev split: first 15 PathSuite maps (3 per family, includes PathSuite09_Combs),
  // all 8 concave escapes, Traffic opposed2+opposed8, trap + kingdiagonal.
  const devPathMaps = pathMaps.slice(0, 15);

  for (const suite of suites) {
    if (suite === 'dev') {
      for (const m of devPathMaps) jobs.push({ group: 'path-dev', map: m, bot: botFor('bench', p), horizon: 2000 });
      for (const m of concaveMaps) jobs.push({ group: 'concave-escape', map: m, bot: botFor('concave', p), horizon: 2000 });
      for (const m of trafficMaps) {
        for (const mode of ['opposed2', 'opposed8']) {
          jobs.push({ group: `traffic-${mode}`, map: m, bot: botFor('traffic', p, mode), horizon: 600 });
        }
      }
      jobs.push({ group: 'trap', map: 'BugNavSingleAgentTrap', bot: botFor('trap', p), horizon: 2000 });
      jobs.push({ group: 'kingdiag', map: 'BugNavSingleAgentTrap', bot: botFor('kingdiag', p), horizon: 2000 });
    } else if (suite === 'official-single') {
      for (const m of officialMaps) jobs.push({ group: 'official-single', map: m, bot: botFor('bench', p), horizon: 2000 });
    } else if (suite === 'traffic-opposed8') {
      for (const m of trafficMaps) jobs.push({ group: 'traffic-opposed8', map: m, bot: botFor('traffic', p, 'opposed8'), horizon: 600 });
    } else if (suite === 'ma-opposed12') {
      for (const m of maMaps) jobs.push({ group: 'ma-opposed12', map: m, bot: botFor('ma', p, 'opposed12'), horizon: 600 });
    } else if (suite === 'path-full') {
      for (const m of pathMaps) jobs.push({ group: 'path-full', map: m, bot: botFor('bench', p), horizon: 2000 });
    } else if (suite === 'holdout-gen') {
      for (const m of genMaps) jobs.push({ group: 'holdout-gen', map: m, bot: botFor('bench', p), horizon: 2000 });
    } else if (suite === 'concave') {
      for (const m of concaveMaps) jobs.push({ group: 'concave-escape', map: m, bot: botFor('concave', p), horizon: 2000 });
    } else if (suite === 'multiagent') {
      for (const m of maMaps) {
        for (const mode of ['solo', 'platoon6', 'opposed4', 'opposed12']) {
          jobs.push({ group: `ma-${mode}`, map: m, bot: botFor('ma', p, mode), horizon: 600 });
        }
      }
    } else if (suite === 'traffic-full') {
      for (const m of trafficMaps) {
        for (const mode of ['solo', 'solob', 'platoon8', 'opposed2', 'opposed8']) {
          jobs.push({ group: `traffic-${mode}`, map: m, bot: botFor('traffic', p, mode), horizon: 600 });
        }
      }
    } else if (suite === 'obstructions') {
      jobs.push({ group: 'trap', map: 'BugNavSingleAgentTrap', bot: botFor('trap', p), horizon: 2000 });
      jobs.push({ group: 'kingdiag', map: 'BugNavSingleAgentTrap', bot: botFor('kingdiag', p), horizon: 2000 });
    } else {
      throw new Error(`Unknown suite: ${suite}`);
    }
  }
  return jobs;
}

function runProcess(cmd, cmdArgs) {
  return new Promise((resolve, reject) => {
    const child = spawn(cmd, cmdArgs, { stdio: ['ignore', 'pipe', 'pipe'] });
    let out = '';
    let err = '';
    child.stdout.on('data', d => { out += d.toString(); });
    child.stderr.on('data', d => { err += d.toString(); });
    child.on('error', reject);
    child.on('close', code => resolve({ code, out, err }));
  });
}

function parseCsv(file) {
  const lines = fs.readFileSync(file, 'utf8').trim().split(/\r?\n/);
  if (lines.length <= 1) return [];
  const keys = lines[0].split(',');
  return lines.slice(1).map(line => {
    const vals = line.split(',');
    const obj = {};
    for (let i = 0; i < keys.length; i++) obj[keys[i]] = vals[i] ?? '';
    return obj;
  });
}

async function runJob(job) {
  const dest = path.join(outRoot, job.group, job.bot, job.map);
  fs.mkdirSync(dest, { recursive: true });
  const replay = path.join(dest, 'match.bc26');

  const engineArgs = [
    ...commonJvm,
    `-Dbc.game.team-a=${job.bot}`,
    `-Dbc.game.team-b=${job.bot}`,
    `-Dbc.game.team-a.package=${job.bot}`,
    `-Dbc.game.team-b.package=${job.bot}`,
    `-Dbc.game.maps=${job.map}`,
    `-Dbc.server.save-file=${replay}`,
    '-cp', cpEngine,
    'battlecode.server.Main',
    '-c=-',
  ];

  const r1 = await runProcess('java', engineArgs);
  if (r1.code !== 0) {
    throw new Error(`Engine failed (${job.group}/${job.bot}/${job.map}): ${r1.err}\n${r1.out}`);
  }
  const combined1 = r1.out + '\n' + r1.err;
  if (/Exception|Illegal action|Unexpected exception|timed out|StackOverflowError|OutOfMemoryError/.test(combined1)) {
    throw new Error(`Bot exception (${job.group}/${job.bot}/${job.map}): ${combined1.slice(0, 600)}`);
  }

  const r2 = await runProcess('java', [
    '-cp', cpAnalyze,
    'pathanalysis.PathPerformanceAnalyzer',
    replay, 'maps', job.map, dest,
  ]);
  if (r2.code !== 0) {
    throw new Error(`Analyzer failed (${job.group}/${job.bot}/${job.map}): ${r2.err}\n${r2.out}`);
  }

  // Delete replay file after analysis to save disk space
  try { fs.unlinkSync(replay); } catch {}

  const summaryRows = parseCsv(path.join(dest, 'path-summary.csv'));
  const traceRows = parseCsv(path.join(dest, 'path-trace.csv'));

  let peakBytecodes = 0;
  let bytecodeLimitHits = 0;
  let maxRound = 0;
  for (const t of traceRows) {
    const bc = Number(t.bytecodes_used);
    if (bc > peakBytecodes) peakBytecodes = bc;
    if (bc >= 17500) bytecodeLimitHits++;
    const rd = Number(t.round);
    if (rd > maxRound) maxRound = rd;
  }

  // Compute waits & revisits from trace per episode
  const traceByRobot = new Map();
  for (const t of traceRows) {
    let arr = traceByRobot.get(t.robot_id);
    if (!arr) { arr = []; traceByRobot.set(t.robot_id, arr); }
    arr.push(t);
  }

  let waits = 0, revisits = 0;
  for (const r of summaryRows) {
    const rStart = Number(r.assignment_round);
    const rEnd = Number(r.finish_round);
    const rTrace = (traceByRobot.get(r.robot_id) || []).filter(t => {
      const rd = Number(t.round);
      return rd >= rStart && rd <= rEnd;
    });
    const seen = new Set();
    let prev = null;
    for (const t of rTrace) {
      const key = `${t.x},${t.y}`;
      if (prev !== null) {
        if (key === prev) waits++;
        else if (seen.has(key)) revisits++;
      }
      seen.add(key);
      prev = key;
    }
  }

  const reachable = summaryRows.filter(r => r.optimal_steps !== '');
  const reached = reachable.filter(r => r.status === 'reached');
  const sumNum = (arr, k) => arr.reduce((a, b) => a + Number(b[k] || 0), 0);

  const actualSteps = sumNum(reached, 'actual_steps');
  const optimalSteps = sumNum(reached, 'optimal_steps');
  const activeBytecodes = sumNum(summaryRows, 'total_bytecodes');
  const activeTurns = sumNum(summaryRows, 'observed_turns');
  const lastArrivalElapsed = (reachable.length > 0 && reached.length === reachable.length)
    ? Math.max(...reached.map(r => Number(r.finish_round))) - Math.min(...reachable.map(r => Number(r.assignment_round)))
    : null;

  return {
    group: job.group,
    map: job.map,
    family: job.map.includes('_') ? job.map.split('_').slice(1).join('_') : job.map,
    bot: job.bot,
    assignments: summaryRows.length,
    reachable: reachable.length,
    reached: reached.length,
    failed_reachable: reachable.length - reached.length,
    actual_steps: actualSteps,
    optimal_steps: optimalSteps,
    stretch: optimalSteps > 0 ? actualSteps / optimalSteps : null,
    waits,
    revisits,
    last_arrival_elapsed: lastArrivalElapsed,
    active_bytecodes: activeBytecodes,
    active_turns: activeTurns,
    peak_bytecodes: peakBytecodes,
    bytecode_limit_hits: bytecodeLimitHits,
    max_round: maxRound,
  };
}

async function main() {
  fs.mkdirSync(outRoot, { recursive: true });
  const jobs = buildJobs(suitesArg, planner);
  const t0 = Date.now();
  console.log(`[${tag}] Running ${jobs.length} matches (planner=${planner}, workers=${workers}, suites=${suitesArg.join(',')})...`);

  const results = new Array(jobs.length);
  let nextIdx = 0;
  let completed = 0;

  async function worker() {
    while (true) {
      const idx = nextIdx++;
      if (idx >= jobs.length) break;
      results[idx] = await runJob(jobs[idx]);
      completed++;
      if (completed % 10 === 0 || completed === jobs.length) {
        const sec = ((Date.now() - t0) / 1000).toFixed(1);
        process.stdout.write(`  [${completed}/${jobs.length}] ${sec}s\n`);
      }
    }
  }

  await Promise.all(Array.from({ length: Math.min(workers, jobs.length) }, () => worker()));

  const groupNames = [...new Set(results.map(r => r.group))];
  const sum = (arr, k) => arr.reduce((a, b) => a + (Number(b[k]) || 0), 0);
  const groups = groupNames.map(g => {
    const rs = results.filter(r => r.group === g);
    const opt = sum(rs, 'optimal_steps');
    const act = sum(rs, 'actual_steps');
    const actBc = sum(rs, 'active_bytecodes');
    const actT = sum(rs, 'active_turns');
    const makespans = rs.map(r => r.last_arrival_elapsed).filter(v => v !== null);
    return {
      group: g,
      matches: rs.length,
      reached: sum(rs, 'reached'),
      reachable: sum(rs, 'reachable'),
      completion: sum(rs, 'reachable') > 0 ? sum(rs, 'reached') / sum(rs, 'reachable') : 0,
      stretch: opt > 0 ? act / opt : null,
      actual_steps: act,
      optimal_steps: opt,
      waits: sum(rs, 'waits'),
      revisits: sum(rs, 'revisits'),
      mean_makespan: makespans.length === rs.length && makespans.length > 0
        ? makespans.reduce((a, b) => a + b, 0) / makespans.length : null,
      all_finished_matches: makespans.length,
      active_bc_per_turn: actT > 0 ? actBc / actT : 0,
      peak_bc: Math.max(...rs.map(r => r.peak_bytecodes)),
      bc_limit_hits: sum(rs, 'bytecode_limit_hits'),
    };
  });

  // Per-family summary for path-dev, path-full, holdout-gen
  const familyGroups = {};
  for (const g of ['path-dev', 'path-full', 'holdout-gen']) {
    const rs = results.filter(r => r.group === g);
    if (rs.length === 0) continue;
    const fams = [...new Set(rs.map(r => r.family))];
    familyGroups[g] = fams.map(f => {
      const frs = rs.filter(r => r.family === f);
      const opt = sum(frs, 'optimal_steps');
      const act = sum(frs, 'actual_steps');
      return {
        family: f,
        reached: sum(frs, 'reached'),
        reachable: sum(frs, 'reachable'),
        stretch: opt > 0 ? Number((act / opt).toFixed(4)) : null,
      };
    });
  }

  const summary = {
    tag,
    planner,
    suites: suitesArg,
    elapsed_sec: Number(((Date.now() - t0) / 1000).toFixed(2)),
    total_matches: results.length,
    peak_bc: Math.max(...results.map(r => r.peak_bytecodes)),
    bc_limit_hits: sum(results, 'bytecode_limit_hits'),
    groups,
    families: familyGroups,
    trials: results,
  };

  fs.writeFileSync(path.join(outRoot, 'summary.json'), JSON.stringify(summary, null, 2) + '\n');

  console.log(`\n=== ${tag} (${summary.elapsed_sec}s, peak_bc=${summary.peak_bc}, limit_hits=${summary.bc_limit_hits}) ===`);
  for (const g of groups) {
    const pct = (g.completion * 100).toFixed(1) + '%';
    const str = g.stretch !== null ? g.stretch.toFixed(3) + 'x' : 'N/A';
    const mk = g.mean_makespan !== null ? ` makespan=${g.mean_makespan.toFixed(1)}` : '';
    console.log(
      `  ${g.group.padEnd(16)} ${String(g.reached).padStart(3)}/${String(g.reachable).padEnd(3)} (${pct.padStart(5)}) ` +
      `stretch=${str.padEnd(7)} waits=${String(g.waits).padStart(4)} rev=${String(g.revisits).padStart(5)} ` +
      `bc/t=${Math.round(g.active_bc_per_turn).toString().padStart(5)} peak=${g.peak_bc}${mk}`
    );
  }
}

main().catch(err => {
  console.error(err);
  process.exit(1);
});
