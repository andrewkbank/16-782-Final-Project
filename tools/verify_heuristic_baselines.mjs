import fs from 'node:fs';
import assert from 'node:assert/strict';
const root = 'reports/heuristics';
function csv(file) {
  const [head, ...rows] = fs.readFileSync(file, 'utf8').trim().split(/\r?\n/);
  const keys = head.split(',');
  return rows.map(r => Object.fromEntries(r.split(',').map((v, i) => [keys[i], v])));
}
const keys = ['robot_id', 'round', 'x', 'y', 'direction', 'move_cooldown', 'turning_cooldown', 'action_cooldown', 'target_x', 'target_y'];
const results = [];
for (const map of fs.readdirSync(root).filter(n => fs.existsSync(`${root}/${n}/audit.csv`))) {
  const old = map.startsWith('Concave') ? `analysis/concavity/concavelrtabench/${map}/path-trace.csv`
    : `analysis/lrta-intrinsics/allmaps/lrtabench/${map}/path-trace.csv`;
  if (!fs.existsSync(old)) { results.push({map, reference: old, status: 'reference-unavailable'}); continue; }
  const before = csv(old), after = csv(`analysis/heuristics/${map}/control/path-trace.csv`);
  assert.deepEqual(after.map(r => keys.map(k => r[k])), before.map(r => keys.map(k => r[k])), `${map}: historical trajectory changed`);
  results.push({map, reference: old, status: 'identical', robot_turns: after.length});
}
fs.writeFileSync(`${root}/historical-trajectory-check.json`, JSON.stringify(results, null, 2) + '\n');
console.log(JSON.stringify(results, null, 2));
