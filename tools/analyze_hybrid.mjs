import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';

const [input = 'analysis/hybrid', output = 'reports/hybrid'] = process.argv.slice(2);
fs.mkdirSync(output, {recursive: true});
function csv(file) {
  const [header, ...lines] = fs.readFileSync(file, 'utf8').trim().split(/\r?\n/);
  const keys = header.split(',');
  return lines.filter(Boolean).map(line => Object.fromEntries(line.split(',').map((v, i) => [keys[i], v])));
}
function write(file, rows) {
  const keys = Object.keys(rows[0]);
  fs.writeFileSync(path.join(output, file), keys.join(',') + '\n' + rows.map(r => keys.map(k => r[k] ?? '').join(',')).join('\n') + '\n');
}
const sum = (rows, key) => rows.reduce((n, r) => n + Number(r[key]), 0);
const ratio = (n, d) => d ? +(n / d).toFixed(4) : '';
const trials = [], episodes = [], allTurns = [];
for (const group of ['suite', 'escape', 'traffic', 'trap']) {
  for (const bot of fs.readdirSync(path.join(input, group)).sort()) {
    for (const map of fs.readdirSync(path.join(input, group, bot)).sort()) {
      const dir = path.join(input, group, bot, map);
      const segments = csv(path.join(dir, 'path-summary.csv'));
      const turns = csv(path.join(dir, 'path-trace.csv'));
      const planner = bot.includes('hybrid') ? 'hybrid' : bot.includes('bugnav') ? 'bugnav' : 'lrta';
      const mode = group === 'traffic' ? bot.replace('traffic' + planner, '') : '';
      assert(turns.length > 0, `Empty replay ${dir}`);
      assert(turns.every(t => +t.bytecodes_used < 17500), `Bytecode limit: ${dir}`);
      assert(+turns.at(-1).round >= (group === 'traffic' ? 600 : 2000), `Short replay ${dir}`);
      const rows = segments.map(s => ({group, map, planner, mode, ...s}));
      episodes.push(...rows);
      allTurns.push(...turns.map(t => ({group, map, planner, mode, ...t})));
      const completed = segments.filter(s => s.status === 'reached');
      const reachable = segments.filter(s => s.optimal_steps !== '' && +s.optimal_steps >= 0);
      let waits = 0, revisits = 0;
      for (let i = 0; i < segments.length; i++) {
        const e = segments[i], seen = new Set();
        let previous = null;
        for (const t of turns.filter(t => t.robot_id === e.robot_id && +t.round >= +e.assignment_round
            && +t.round <= +e.finish_round)) {
          const cell = `${t.x}:${t.y}`;
          if (previous !== null) {
            if (cell === previous) waits++;
            else if (seen.has(cell)) revisits++;
          }
          seen.add(cell); previous = cell;
        }
      }
      trials.push({group, map, planner, mode, assignments: segments.length, reachable: reachable.length,
        reached: completed.length, steps: sum(completed, 'actual_steps'), optimal: sum(completed, 'optimal_steps'),
        stretch: ratio(sum(completed, 'actual_steps'), sum(completed, 'optimal_steps')),
        last_arrival_round: completed.length === segments.length ? Math.max(...completed.map(s => +s.finish_round)) : '',
        last_arrival_elapsed: completed.length === segments.length
          ? Math.max(...completed.map(s => +s.finish_round)) - Math.min(...segments.map(s => +s.assignment_round)) : '',
        wait_rounds: waits, revisits,
        observed_turns: turns.length, peak_bytecodes: Math.max(...turns.map(t => +t.bytecodes_used))});
    }
  }
}
// Targets and robot IDs must match for each benchmark, including paired starts
// for fresh escapes/traffic/trap and the first fixed-schedule assignment.
let targetChecks = 0, startChecks = 0;
for (const e of episodes.filter(e => e.planner === 'hybrid')) {
  for (const planner of ['bugnav', 'lrta']) {
    const other = episodes.find(o => o.group === e.group && o.map === e.map && o.mode === e.mode
      && o.planner === planner && o.robot_id === e.robot_id && o.assignment_round === e.assignment_round);
    assert(other, `Missing paired assignment ${JSON.stringify(e)}`);
    assert.equal(other.target_x, e.target_x); assert.equal(other.target_y, e.target_y); targetChecks++;
    if (e.group !== 'suite' || +e.assignment_round < 200) {
      assert.equal(other.start_x, e.start_x); assert.equal(other.start_y, e.start_y); startChecks++;
    }
  }
}
const aggregates = [];
for (const group of ['suite', 'escape', 'traffic', 'trap']) {
  const modes = group === 'traffic' ? [...new Set(episodes.filter(e => e.group === group).map(e => e.mode))] : [''];
  for (const mode of modes) for (const planner of ['hybrid', 'bugnav', 'lrta']) {
    const es = episodes.filter(e => e.group === group && e.mode === mode && e.planner === planner);
    const done = es.filter(e => e.status === 'reached'), reachable = es.filter(e => e.optimal_steps !== '' && +e.optimal_steps >= 0);
    const ts = allTurns.filter(t => t.group === group && t.mode === mode && t.planner === planner);
    const trialRows = trials.filter(t => t.group === group && t.mode === mode && t.planner === planner);
    const activeTurns = es.reduce((n,e) => n + +e.observed_turns, 0);
    const planned = ts.filter(t => t.expanded_states !== '' && +t.expanded_states > 0);
    aggregates.push({group, mode, planner, maps: new Set(es.map(e => e.map)).size,
      reached: done.length, reachable: reachable.length, completion: ratio(done.length, reachable.length),
      completed_steps: sum(done, 'actual_steps'), completed_optimal: sum(done, 'optimal_steps'),
      completed_stretch: ratio(sum(done, 'actual_steps'), sum(done, 'optimal_steps')),
      wait_rounds: sum(trialRows, 'wait_rounds'), revisits: sum(trialRows, 'revisits'),
      active_bytecodes_per_turn: ratio(sum(es, 'total_bytecodes'), activeTurns),
      search_turns: planned.length,
      mean_expansions: planned.length ? ratio(sum(planned, 'expanded_states'), planned.length) : '',
      max_expansions: planned.length ? planned.reduce((m,t) => Math.max(m, +t.expanded_states), 0) : '',
      peak_bytecodes: ts.reduce((peak, t) => Math.max(peak, +t.bytecodes_used), 0),
      turns: ts.length, turns_at_limit: ts.filter(t => +t.bytecodes_used >= 17500).length});
  }
}
write('trials.csv', trials); write('episodes.csv', episodes); write('aggregate.csv', aggregates);
const pairs = [];
for (const e of episodes.filter(e => e.group === 'suite' && e.planner === 'hybrid')) {
  for (const planner of ['bugnav', 'lrta']) {
    const other = episodes.find(o => o.group === e.group && o.map === e.map && o.planner === planner
      && o.robot_id === e.robot_id && o.assignment_round === e.assignment_round);
    if (other.start_x === e.start_x && other.start_y === e.start_y) pairs.push({map: e.map,
      robot_id: e.robot_id, assignment_round: e.assignment_round, baseline: planner,
      hybrid_status: e.status, baseline_status: other.status,
      hybrid_steps: e.actual_steps, baseline_steps: other.actual_steps,
      optimal_steps: e.optimal_steps});
  }
}
write('matched-suite.csv', pairs);
const sources = ['src/hybrid/HybridNavigator.java', 'src/hybrid/GuidedBugNav.java',
  'src/lrta/LearningRealTimeAStar.java', 'src/pathplanner/BugNav.java', 'src/trafficbench/TrafficTrial.java',
  'tools/benchmark_hybrid.ps1', 'tools/analyze_hybrid.mjs', 'test/hybrid/GuidedBugNavTest.java',
  'test/pathanalysis/PathPerformanceAnalyzer.java', 'build.gradle', 'engine_version.txt',
  `build/battlecode26-java-${fs.readFileSync('engine_version.txt', 'utf8').trim()}.jar`,
  ...new Set(trials.map(t => `maps/${t.map}.map26`)),
  ...new Set(trials.map(t => `src/${t.group === 'suite' ? (t.planner === 'hybrid' ? 'hybridbench' : t.planner === 'bugnav' ? 'bugnavbench' : 'lrtabench')
    : t.group === 'escape' ? 'concave' + t.planner + 'bench'
    : t.group === 'trap' ? t.planner + 'counterexample' : 'traffic' + t.planner + t.mode}/RobotPlayer.java`))];
fs.writeFileSync(path.join(output, 'provenance.json'), JSON.stringify({generated_at: new Date().toISOString(),
  input, targetChecks, startChecks, trials: trials.length, observedTurns: allTurns.length,
  sha256: Object.fromEntries(sources.map(p => [p, createHash('sha256').update(fs.readFileSync(p)).digest('hex')]))}, null, 2) + '\n');
const fmt = x => typeof x === 'number' ? x.toLocaleString('en-US', {maximumFractionDigits: 3}) : x;
const table = (headers, rows) => '| ' + headers.join(' | ') + ' |\n|' + headers.map(() => '---').join('|')
  + '|\n' + rows.map(r => '| ' + r.map(fmt).join(' | ') + ' |').join('\n');
const report = [
  '# Hybrid Bugnav / LSS-LRTA* benchmark',
  '',
  `${trials.length} fresh engine matches; ${allTurns.length.toLocaleString('en-US')} observed baby turns. `
    + `${targetChecks} cross-planner target checks and ${startChecks} paired-start checks passed. `
    + 'All recorded turns stayed below 17,500 bytecodes. The runner rejects bot exceptions and incomplete analysis.',
  '',
  '## Fixed 200-round target schedule',
  '',
  table(['Planner', 'Reached / reachable', 'Completed-route stretch', 'Active bytecodes / turn', 'Peak', 'Mean / max expansions'],
    aggregates.filter(a => a.group === 'suite').map(a => [a.planner, `${a.reached} / ${a.reachable}`,
      a.completed_stretch, a.active_bytecodes_per_turn, a.peak_bytecodes,
      a.mean_expansions === '' ? '—' : `${a.mean_expansions} / ${a.max_expansions}`])),
  '',
  'All planners receive identical goal schedules. Their later start positions differ as prior routes finish differently. '
    + 'Stretch uses completed reachable routes only, so it must be read alongside completion and is not a paired route comparison. '
    + 'Active bytecodes include the assignment and unfinished episode turns, excluding idle time after arrival. '
    + 'Expansion statistics cover nonzero-search turns. [Matched starts and goals](matched-suite.csv) provide a narrower paired subset.',
  '',
  '## Fresh concave escapes and open controls',
  '',
  table(['Map', 'Hybrid steps', 'Bugnav steps', 'LRTA* steps'],
    [...new Set(trials.filter(t => t.group === 'escape').map(t => t.map))].map(map => [map,
      ...['hybrid','bugnav','lrta'].map(p => {
        const t = trials.find(t => t.group === 'escape' && t.map === map && t.planner === p);
        return t.reached === t.assignments ? t.steps : 'unfinished';
      })])),
  '',
  'These trials share the exact initial state and goal. The two open maps are controls; the remaining six require escaping a concavity.',
  '',
  '## Eight opposing robots',
  '',
  'Rounds from the shared target assignment until every robot arrives:',
  '',
  table(['Map', 'Hybrid', 'Bugnav', 'LRTA*'],
    [...new Set(trials.filter(t => t.group === 'traffic').map(t => t.map))].map(map => [map,
      ...['hybrid','bugnav','lrta'].map(p => trials.find(t => t.group === 'traffic' && t.map === map
        && t.mode === 'opposed8' && t.planner === p).last_arrival_elapsed || 'unfinished')])),
  '',
  'The traffic run also covers solo travel in both directions, eight following robots, and two opposing robots. '
    + 'See [all traffic aggregates](aggregate.csv) and [per-map trials](trials.csv), including stationary rounds and moving revisits. '
    + 'A stationary round does not by itself prove robot blockage. These scenarios do not establish general deadlock freedom.',
  '',
  '## Boundary trap',
  '',
  table(['Planner', 'Reached', 'Completed steps'], trials.filter(t => t.group === 'trap').map(t => [t.planner,
    `${t.reached} / ${t.assignments}`, t.reached ? t.steps : 'unfinished'])),
  '',
  '## Implementation and reproduction',
  '',
  'The default movement controller is Bugnav. Each turn first completes a bounded LSS-LRTA* search and heuristic backup. '
    + 'Initial wall-following handedness uses the learned candidate values; ties use squared goal distance. '
    + 'Recovery triggers are repeated Bugnav state, failed direction scan with an executable alternative, two confirmed robot-blocked decisions, '
    + 'third cell entry in the last 16 arrivals without new best-distance progress, or two unexplained eligible stationary attempts. '
    + 'Recovery lasts at least four moves (eight on the second episode), requires leaving the trigger region and three clear goal-directed observations before handback, '
    + 'and retains LRTA* control after a third episode. Mode changes retain learning; target changes reset it.',
  '',
  'The loop table is fixed-size and directly indexed. Search reserves 3,500 extra bytecodes for hybrid control on top of LRTA* learning/movement reserves. '
    + 'Thresholds are an initial design, not an optimized parameter sweep. Original Bugnav is unchanged. '
    + 'Standalone LRTA* uses the same learning/movement rule through the new planning-only interface; all baselines were rerun. '
    + 'That refactor adds bytecode overhead, which can change budget-limited expansion counts and trajectories. '
    + 'These are comparisons of the current builds, not a bytecode-identical frozen legacy LRTA* baseline.',
  '',
  '```powershell',
  '.\\tools\\benchmark_hybrid.ps1',
  '# Faster equivalent headless runner (PowerShell 7), reusing valid completed runs:',
  '.\\tools\\benchmark_hybrid.ps1 -Direct -Resume -Workers 3',
  'node tools/analyze_hybrid.mjs analysis/hybrid reports/hybrid',
  '```',
  '',
  'Raw traces and logs: `analysis/hybrid/`. Replays: `matches/hybrid-*.bc26`. '
    + '[Episode summaries](episodes.csv) and [source/map hashes](provenance.json) are retained with this report.',
  '',
];
fs.writeFileSync(path.join(output, 'README.md'), report.join('\n'));
console.log(JSON.stringify({targetChecks, startChecks, trials: trials.length, aggregates}, null, 2));
