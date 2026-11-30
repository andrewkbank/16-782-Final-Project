import fs from 'node:fs';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';

const output = 'reports/navigation-obstructions';
fs.mkdirSync(output, {recursive: true});
function csv(file) {
  const [header, ...lines] = fs.readFileSync(file, 'utf8').trim().split(/\r?\n/);
  const keys = header.split(',');
  return lines.map(line => Object.fromEntries(line.split(',').map((v, i) => [keys[i], v])));
}
const results = [], samples = [];
let turns = 0, peak = 0;
for (const scenario of ['king', 'kingdiagonal', 'wallgoal', 'kinggoal']) {
  for (const planner of ['hybrid', 'bugnav', 'lrta']) {
    const bot = `${scenario}${planner}repro`, dir = `analysis/navigation-obstructions/${bot}`;
    const [episode] = csv(`${dir}/path-summary.csv`), trace = csv(`${dir}/path-trace.csv`);
    const log = fs.readFileSync(`${dir}/run.log`, 'utf8');
    assert(!/Exception|timed out|Illegal action|OutOfMemoryError/.test(log), bot);
    assert.equal(+trace.at(-1).round, 2000, bot);
    assert(trace.every(t => +t.bytecodes_used < 17500), bot);
    turns += trace.length;
    peak = Math.max(peak, ...trace.map(t => +t.bytecodes_used));
    if (scenario === 'king' || (scenario === 'kingdiagonal' && planner === 'bugnav')) {
      assert.equal(episode.status, 'reached', bot);
      assert.equal(+episode.actual_steps, 6, bot);
      assert.equal(+episode.optimal_steps, 6, bot);
    } else if (scenario === 'kingdiagonal') {
      assert.equal(episode.status, 'match-ended', bot);
      assert.equal(+episode.optimal_steps, 6, bot);
      const tail = trace.slice(-100);
      assert.deepEqual([...new Set(tail.map(t => `${t.x},${t.y}`))].sort(), ['2,5', '3,5']);
      for (let i = 1; i < tail.length; i++) assert.notEqual(tail[i].x, tail[i - 1].x);
      if (planner === 'hybrid') assert(log.includes('round=4 at=[3, 5] mode=LRTA_RECOVERY:ROBOT_BLOCK'));
      if (planner === 'lrta') assert(log.includes('round=2000 at=[2, 5] mode=LRTA hHere=3 hKingEdge=3'));
    } else {
      assert.equal(episode.status, 'unreachable-stalled', bot);
      assert.equal(episode.optimal_steps, '', bot);
    }
    results.push({scenario, planner, ...episode});
    samples.push(...trace.filter(t => +t.round <= 12 || +t.round >= 1995).map(t => ({scenario, planner, ...t})));
  }
}
function write(name, rows) {
  const keys = Object.keys(rows[0]);
  fs.writeFileSync(`${output}/${name}`, keys.join(',') + '\n' + rows.map(r => keys.map(k => r[k]).join(',')).join('\n') + '\n');
}
write('summary.csv', results); write('trace-excerpts.csv', samples);
const counts = {};
for (const goal of csv(`${output}/goal-classification.csv`)) counts[goal.classification] = (counts[goal.classification] || 0) + 1;
assert.equal(counts.reachable, 702); assert.equal(counts.wall, 85); assert.equal(counts.king_footprint, 13);
const sources = ['src/navigationrepro/NavigationRepro.java', 'src/hybrid/HybridNavigator.java',
  'src/hybrid/GuidedBugNav.java', 'src/lrta/LearningRealTimeAStar.java', 'src/pathplanner/BugNav.java',
  'src/hybridbench/RobotPlayer.java', 'test/pathanalysis/ObstructionGoalAudit.java',
  'tools/reproduce_navigation_obstructions.ps1', 'tools/analyze_navigation_obstructions.mjs',
  'maps/BugNavSingleAgentTrap.map26'];
fs.writeFileSync(`${output}/provenance.json`, JSON.stringify({generated_at: new Date().toISOString(),
  matches: results.length, turns, peak_bytecodes: peak, goal_counts: counts,
  sha256: Object.fromEntries(sources.map(p => [p, createHash('sha256').update(fs.readFileSync(p)).digest('hex')]))}, null, 2) + '\n');
console.log(JSON.stringify({matches: results.length, turns, peak, goalCounts: counts, assertions: 'passed'}));
