"""Audit current-build Battlecode benchmarks; plot only like-for-like jobs.

Run from the repository root. Uses raw benchmark_tuning.mjs outputs, never the
archived hybrid-tuning values. Does not execute matches or modify Java code.
"""
import csv
import json
from collections import Counter
from pathlib import Path

BUBBLE = 'analysis/bubble-comparison/bubblelrta'
PATHS = {
    'BugNav': Path('analysis/bubble-controls/bugnav'),
    'LSS-LRTA*': Path('analysis/bubble-controls/lrta'),
    'Hybrid': Path('analysis/bubble-controls/hybrid'),
    'Bubble LSS-LRTA*': Path(BUBBLE),
}
GROUPS = {
    'holdout-gen': 'Held-out (32 maps)',
    'concave-escape': 'Concave / open controls (8)',
    'traffic-opposed8': 'Opposed 4v4 (4)',
    'ma-opposed12': 'Opposed 6v6 (6)',
    'official-single': 'Official fixed targets (43)',
}
OUT = Path('reports/bubble-verified')
OUT.mkdir(parents=True, exist_ok=True)


def read_summary(root):
    f = root / 'summary.json'
    return json.loads(f.read_text(encoding='utf-8')) if f.exists() else None


def to_num(value, fallback=0):
    return float(value) if value not in (None, '') else fallback


def read_assignments(root, jobs):
    episodes = {}
    for job in jobs:
        f = root / job['group'] / job['bot'] / job['map'] / 'path-summary.csv'
        if not f.exists():
            episodes[(job['group'], job['map'])] = None
            continue
        with f.open(newline='', encoding='utf-8') as stream:
            rows = list(csv.DictReader(stream))
        # Same target and assignment window, irrespective of robot ID and the
        # current position, identifies a comparable task; Counter keeps duplicates.
        episodes[(job['group'], job['map'])] = Counter(
            (r['assignment_round'], r['target_x'], r['target_y']) for r in rows
        )
    return episodes


summaries = {label: read_summary(root) for label, root in PATHS.items()}
lines = ['BATTLECODE NAVIGATION BENCHMARK AUDIT',
         'Current-build, fixed-schedule comparison. No archived values substituted.', '']
for label, obj in summaries.items():
    if obj is None:
        lines.append(f'MISSING: {label}: {PATHS[label] / "summary.json"}')
        continue
    lines.append(f'{label}: {obj.get("total_matches")} matches, '
                 f'{obj.get("bc_limit_hits", "?")} bytecode-limit hits; '
                 f'peak {obj.get("peak_bc", "?")}')
    for g in obj.get('groups', []):
        if g.get('group') in GROUPS:
            jobs = [t for t in obj.get('trials', []) if t.get('group') == g['group']]
            assigned = sum(int(t.get('assignments', 0)) for t in jobs)
            unreachable = assigned - int(g['reachable'])
            lines.append(f'  {g["group"]}: assigned={assigned}, reachable={g["reachable"]}, '
                         f'reached={g["reached"]}, not-reachable={unreachable}, '
                         f'peak={g.get("peak_bc")}, limit-hits={g.get("bc_limit_hits")}')
    lines.append('')

bubble = summaries['Bubble LSS-LRTA*']
if bubble is None:
    raise SystemExit('Missing bubble summary. Expected ' + BUBBLE + '/summary.json')

# Find the actual robot rounds that were at or above the engine bytecode cap.
# An output named "reserve2000" is not evidence of changed source; inspect this trace.
overruns = []
for job in bubble.get('trials', []):
    if not job.get('bytecode_limit_hits'): continue
    trace = PATHS['Bubble LSS-LRTA*'] / job['group'] / job['bot'] / job['map'] / 'path-trace.csv'
    if not trace.exists():
        lines.append('MISSING TRACE: ' + str(trace))
        continue
    with trace.open(newline='', encoding='utf-8') as f:
        for t in csv.DictReader(f):
            if to_num(t.get('bytecodes_used')) >= 17500:
                overruns.append({'group': job['group'], 'map': job['map'],
                                 'robot_id': t['robot_id'], 'round': t['round'],
                                 'bytecodes_used': t['bytecodes_used'],
                                 'expanded_states': t.get('expanded_states', '')})
if overruns:
    with (OUT / 'bubble_overlimit_rounds.csv').open('w', newline='', encoding='utf-8') as f:
        writer = csv.DictWriter(f, fieldnames=list(overruns[0]))
        writer.writeheader(); writer.writerows(overruns)
    lines.append(f'Bytecode limit rounds located: {len(overruns)}. See reports/bubble-verified/bubble_overlimit_rounds.csv')
    counts = Counter((t['group'], t['map']) for t in overruns)
    lines.extend(f'  {group} / {mapname}: {count} offending turns' for (group, mapname), count in counts.most_common(10))
    lines.append('')

if any(summaries[p] is None for p in ('BugNav', 'LSS-LRTA*', 'Hybrid')):
    lines.extend(['', 'NOT PRESENTATION-READY: Current-build controls missing.',
                  'Run each control using --suites holdout-gen,concave,traffic-opposed8,ma-opposed12,official-single,obstructions',
                  'The archived 567/743 denominators cannot be treated as paired with bubble 640/841.'])
    result = '\n'.join(lines) + '\n'
    (OUT / 'audit.txt').write_text(result, encoding='utf-8')
    print(result)
    raise SystemExit(0)

# Require the same match set and the same target schedule; missing or differing
# path-summary CSVs are reported rather than silently accepted.
case_by_name = {}
schedule_by_name = {}
for label, obj in summaries.items():
    jobs = [t for t in obj.get('trials', []) if t.get('group') in GROUPS]
    case_by_name[label] = {(t['group'], t['map']): t for t in jobs}
    schedule_by_name[label] = read_assignments(PATHS[label], jobs)

eligible = []
for group in GROUPS:
    base_keys = {key for key in case_by_name['Bubble LSS-LRTA*'] if key[0] == group}
    if not base_keys:
        lines.append('NOT RUN: ' + group)
        continue
    reasons = []
    for label in PATHS:
        this_keys = {key for key in case_by_name[label] if key[0] == group}
        if this_keys != base_keys:
            reasons.append(f'{label}: different map list, missing={len(base_keys - this_keys)}, extra={len(this_keys - base_keys)}')
            continue
        for key in base_keys:
            a = schedule_by_name[label].get(key)
            b = schedule_by_name['Bubble LSS-LRTA*'].get(key)
            if a is None or b is None:
                reasons.append(f'{label} {key[1]}: missing path-summary.csv')
                continue
            if a != b:
                reasons.append(f'{label} {key[1]}: different target schedule ({sum(a.values())} vs {sum(b.values())})')
    if reasons:
        lines.append('NOT COMPARABLE: ' + group + ': ' + '; '.join(reasons[:8]))
    else:
        eligible.append(group)
        lines.append('MATCHED: ' + group + f' ({len(base_keys)} maps, identical target schedules)')

if not eligible:
    lines.append('No matched groups: figures were not generated.')
    result = '\n'.join(lines) + '\n'
    (OUT / 'audit.txt').write_text(result, encoding='utf-8')
    print(result)
    raise SystemExit(1)

# Recompute the reported group metrics directly from per-match observations.
rows = []
for g in eligible:
    for label in PATHS:
        trials = [t for (group, _), t in case_by_name[label].items() if group == g]
        reach = sum(int(t['reachable']) for t in trials)
        hit = sum(int(t['reached']) for t in trials)
        actual = sum(to_num(t.get('actual_steps')) for t in trials)
        optimum = sum(to_num(t.get('optimal_steps')) for t in trials)
        bc_hits = sum(int(t.get('bytecode_limit_hits', 0)) for t in trials)
        peak = max(int(t.get('peak_bytecodes', 0)) for t in trials)
        rows.append({'group': g, 'planner': label, 'reached': hit, 'reachable': reach,
                     'completion_pct': round(100*hit/reach, 3) if reach else '',
                     'stretch': round(actual/optimum, 4) if optimum else '',
                     'bc_limit_hits': bc_hits, 'peak_bc': peak,
                     'maps': len(trials)})

with (OUT / 'matched_metrics.csv').open('w', newline='', encoding='utf-8') as f:
    wr = csv.DictWriter(f, fieldnames=list(rows[0]))
    wr.writeheader(); wr.writerows(rows)

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
import numpy as np

palette = {'BugNav': '#D47B8C', 'LSS-LRTA*': '#DEA53B',
           'Hybrid': '#4C95AA', 'Bubble LSS-LRTA*': '#8B69B7'}
names = list(PATHS)
w = .77 / len(names)
xs = np.arange(len(eligible))

for metric, fn, ylabel, chart_title in [
    ('completion_pct', 'completion_verified', 'Reachable targets completed (%)',
     'Same-build completion • identical target schedules'),
    ('stretch', 'path_stretch_verified', 'Completed-route steps / static BFS steps (lower is better)',
     'Same-build completed-route stretch • matching target schedules'),
]:
    fig, ax = plt.subplots(figsize=(max(11, len(eligible) * 2.9), 6))
    for j, label in enumerate(names):
        vals = [next(float(r[metric]) if r[metric] != '' else np.nan
                     for r in rows if r['group'] == g and r['planner'] == label) for g in eligible]
        bars = ax.bar(xs - .385 + (j + .5)*w, vals, width=w*.96,
                      color=palette[label], label=label)
        for g, bar, val in zip(eligible, bars, vals):
            if np.isnan(val): continue
            rr = next(r for r in rows if r['group'] == g and r['planner'] == label)
            value = f"{rr['reached']}/{rr['reachable']}" if metric == 'completion_pct' else f'{val:.2f}×'
            ax.annotate(value, (bar.get_x()+bar.get_width()/2, bar.get_height()),
                        xytext=(0,3), textcoords='offset points', ha='center', va='bottom', fontsize=8, rotation=90 if metric=='completion_pct' else 0)
    ax.set_xticks(xs, [GROUPS[g] for g in eligible])
    ax.set_ylabel(ylabel)
    ax.set_title(chart_title, weight='bold')
    ax.set_ylim(0, 119 if metric == 'completion_pct' else max(2.2, ax.get_ylim()[1]*1.28))
    ax.grid(axis='y', alpha=.16)
    ax.set_axisbelow(True)
    ax.legend(loc='upper center', ncol=4, bbox_to_anchor=(.5, 1.14), frameon=False)
    any_hits = sum(r['bc_limit_hits'] for r in rows)>0
    status = 'PROVISIONAL: bytecode-limit hits detected. Do not claim budget-safe operation.' if any_hits else 'No bytecode-limit hits in these measured runs.'
    fig.text(.5, .012,
             'Only matched runs from the current checkout are shown. Stretch excludes unfinished routes. ' + status,
             ha='center', fontsize=8.7)
    fig.tight_layout(rect=(0,.055,1,.95))
    fig.savefig(OUT / f'{fn}.png', dpi=160)
    fig.savefig(OUT / f'{fn}.svg')
    plt.close(fig)

lines.append('')
if sum(r['bc_limit_hits'] for r in rows)>0:
    lines.append('NOT BUDGET-SAFE: bytecode-limit hits exist, even if charted navigation completion is high.')
lines.append('Generated: matched_metrics.csv, completion_verified.png/svg, path_stretch_verified.png/svg')
result = '\n'.join(lines) + '\n'
(OUT / 'audit.txt').write_text(result, encoding='utf-8')
print(result)
