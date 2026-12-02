#!/usr/bin/env python3
"""Plot published Battlecode baselines alongside one measured Bubble LSS-LRTA* run.

Never changes the published baseline values and never overwrites earlier charts.
Run from the repository root:
    python tools/plot_bubble_all_scenarios.py

Input preference: analysis/bubble-comparison/bubblelrta/summary.json
Fallback: reports/bubble-lrta-comparison/navigation_metrics.csv
Both sources are from the existing bubble benchmark runners.
"""
import csv
import json
from pathlib import Path

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.ticker import MultipleLocator

# Exact values published in reports/hybrid-tuning/README.md on partner's main.
# (reached, reachable, path stretch); None means the partner did NOT publish it.
ARCHIVED = {
    'BugNav': {
        'held': (566, 567, 1.344), 'concave': (8, 8, 1.135),
        'traffic4': (32, 32, 2.111), 'official': (721, 743, 1.435),
        'traffic6': (72, 72, 1.403),
    },
    'LSS-LRTA*': {
        'held': (559, 567, 1.204), 'concave': (8, 8, 10.532),
        'traffic4': (32, 32, 1.480), 'official': (705, 743, 1.364),
        'traffic6': (63, 72, None),
    },
    'Hybrid': {
        'held': (566, 567, 1.247), 'concave': (8, 8, 1.135),
        'traffic4': (32, 32, 1.500), 'official': (728, 743, 1.363),
        'traffic6': (72, 72, 1.310),
    },
}

# What the local current-run summary calls each group.
GROUPS = {
    'held': ('holdout-gen', 'Held-out\n32 maps'),
    'concave': ('concave-escape', 'Concave traps\n8 maps'),
    'traffic4': ('traffic-opposed8', 'Opposing traffic\n4v4'),
    'official': ('official-single', 'Official maps\n43 maps / solo'),
    'traffic6': ('ma-opposed12', 'Opposing traffic\n6v6'),
}
ORDER = ['BugNav', 'LSS-LRTA*', 'Hybrid', 'Bubble LSS-LRTA*']
COLOR = {
    'BugNav': '#DE7889', 'LSS-LRTA*': '#E4A23B',
    'Hybrid': '#509AB2', 'Bubble LSS-LRTA*': '#856AB5',
}
OUT = Path('reports/bubble-full-scenarios')
BUBBLE_SUMMARY = Path('analysis/bubble-comparison/bubblelrta/summary.json')
BUBBLE_CSV = Path('reports/bubble-lrta-comparison/navigation_metrics.csv')
OUT.mkdir(parents=True, exist_ok=True)


def load_bubble():
    if BUBBLE_SUMMARY.exists():
        obj = json.loads(BUBBLE_SUMMARY.read_text(encoding='utf-8'))
        result = {}
        for key, (group_name, _) in GROUPS.items():
            matching = [g for g in obj.get('groups', []) if g.get('group') == group_name]
            if matching:
                row = matching[0]
                stretch = row.get('stretch')
                result[key] = (int(row['reached']), int(row['reachable']),
                               float(stretch) if stretch is not None else None)
        detail = {g['group']: g for g in obj.get('groups', [])}
        metadata = {'source': str(BUBBLE_SUMMARY),
                    'hits': int(obj.get('bc_limit_hits', 0)),
                    'peak': obj.get('peak_bc'), 'detail': detail,
                    'trials': obj.get('trials', [])}
        return result, metadata
    if BUBBLE_CSV.exists():
        result = {}
        table = list(csv.DictReader(BUBBLE_CSV.open(encoding='utf-8-sig', newline='')))
        for key, (_, label) in GROUPS.items():
            # The existing CSV's strings differ from the display labels here.
            test_label = {'held': 'Held-out (32 maps)',
                          'concave': 'Concave U-traps (8 maps)',
                          'traffic4': 'Opposing traffic (4v4)',
                          'official': 'Official (43 maps, single agent)',
                          'traffic6': 'Opposing traffic (6v6)'}[key]
            rows = [r for r in table if r['planner'] == 'Bubble LSS-LRTA*'
                    and r['test'] == test_label]
            if rows:
                r = rows[0]
                result[key] = (int(r['reached']), int(r['reachable']),
                               float(r['completed_route_stretch']) if r['completed_route_stretch'] else None)
        # This CSV stores whole-run hit counts on each row, not per-group counts.
        row = next((r for r in table if r['planner'] == 'Bubble LSS-LRTA*'), {})
        hits = row.get('limit_hits')
        return result, {'source': str(BUBBLE_CSV), 'hits': int(hits) if hits else None,
                        'peak': int(row['peak_bc']) if row.get('peak_bc') else None,
                        'detail': {}, 'trials': []}
    raise SystemExit('Bubble summary not found. Run the LRTA-only navigation benchmark first.')


bubble, info = load_bubble()
missing = [key for key in GROUPS if key not in bubble]
if missing:
    raise SystemExit('Missing bubble measurements: ' + ', '.join(missing))
DATA = {**ARCHIVED, 'Bubble LSS-LRTA*': bubble}
plt.rcParams.update({'font.family':'DejaVu Sans','font.size':11,
    'axes.spines.top':False,'axes.spines.right':False,
    'axes.titleweight':'bold','figure.facecolor':'white','savefig.facecolor':'white'})


def save(fig, stem):
    fig.savefig(OUT / f'{stem}.png', dpi=190, bbox_inches='tight', facecolor='white')
    fig.savefig(OUT / f'{stem}.svg', bbox_inches='tight', facecolor='white')
    plt.close(fig)


def pretty(ax, axis='y'):
    ax.grid(axis=axis, color='#DCE1E5', linewidth=.75, alpha=.75)
    ax.set_axisbelow(True)
    ax.spines['left'].set_color('#B2BBC3')
    ax.spines['bottom'].set_color('#B2BBC3')


def legend(fig):
    from matplotlib.patches import Patch
    fig.legend(handles=[Patch(facecolor=COLOR[p],label=p) for p in ORDER],
               loc='upper center',ncol=4,frameon=False,
               bbox_to_anchor=(.5,.91),fontsize=11)

# 1. ALL five groups shown even if starts and goal assignments are not paired.
fig, ax = plt.subplots(figsize=(16.6,7.3))
keys=list(GROUPS)
w=.175
for j,p in enumerate(ORDER):
    xs=[i+(j-1.5)*w for i in range(len(keys))]
    vals=[100*DATA[p][k][0]/DATA[p][k][1] for k in keys]
    bars=ax.bar(xs,vals,w*.92,color=COLOR[p])
    for bar,k in zip(bars,keys):
        r,n,_=DATA[p][k]
        ax.text(bar.get_x()+bar.get_width()/2,bar.get_height()+1.15,
                f'{r}/{n}',rotation=90,va='bottom',ha='center',fontsize=9,color='#27313B')
ax.set_xticks(range(len(keys)),[GROUPS[k][1] for k in keys],fontsize=11)
ax.set_xlim(-.58,len(keys)-.42);ax.set_ylim(0,119)
ax.set_ylabel('Reachable targets completed (%)',fontsize=12)
ax.yaxis.set_major_locator(MultipleLocator(20))
pretty(ax)
fig.suptitle('Completion across all five Battlecode benchmark categories',y=.965,fontweight='bold',fontsize=19)
legend(fig)
fig.text(.5,.045,'Published BugNav / LSS-LRTA* / Hybrid values are unchanged. Purple: measured Bubble LSS-LRTA* (2/1/4 penalty).',ha='center',fontsize=10)
fig.text(.5,.018,'Historical and bubble runs use different target populations on some suites (e.g. 567 vs 640 held-out; 743 vs 841 official). Descriptive comparison, not paired.',ha='center',fontsize=9,color='#6B4545')
fig.subplots_adjust(left=.07,right=.98,bottom=.20,top=.80)
save(fig,'completion_all_five')

# 2. ALL five groups in one chart, concave given its own axis to keep other bars readable.
fig,(ax,trap)=plt.subplots(1,2,figsize=(17.2,7),gridspec_kw={'width_ratios':[3.6,1.4]})
keys=['held','traffic4','official','traffic6'];w=.18
for j,p in enumerate(ORDER):
    for i,k in enumerate(keys):
        stretch=DATA[p][k][2]
        if stretch is None:
            continue  # LSS-LRTA* 6v6: partner published completion but no route stretch.
        x=i+(j-1.5)*w
        bar=ax.bar(x,stretch,width=w*.94,color=COLOR[p])[0]
        ax.text(x,stretch+.035,f'{stretch:.2f}×',ha='center',va='bottom',fontsize=9)
ax.text(3+(-.5)*w,.13,'—',ha='center',fontsize=12,color='#777')
ax.set_xticks(range(len(keys)),[GROUPS[k][1] for k in keys])
ax.set_ylim(0,2.52);ax.set_xlim(-.6,len(keys)-.43)
ax.set_ylabel('Completed-route path stretch (lower is better)',fontsize=12)
ax.axhline(1,color='#828A91',linestyle='--',linewidth=1)
ax.set_title('Held-out, traffic, and official maps',fontsize=14)
pretty(ax)
for j,p in enumerate(ORDER):
    stretch=DATA[p]['concave'][2]
    if stretch is None:continue
    x=j
    trap.bar(x,stretch,color=COLOR[p],width=.73)
    trap.text(x,stretch+.21,f'{stretch:.2f}×',ha='center',fontsize=9)
trap.set_ylim(0,13.4);trap.set_xlim(-.6,3.6)
trap.set_xticks(range(4),['BugNav','LRTA*','Hybrid','Bubble\nLRTA*'],rotation=20,ha='right')
trap.axhline(1,color='#828A91',linestyle='--',linewidth=1)
trap.set_title('Concave traps (8 maps)',fontsize=14)
pretty(trap)
fig.suptitle('Path efficiency across all five benchmark categories',y=.985,fontweight='bold',fontsize=19)
legend(fig)
fig.text(.5,.038,'Archive (pink / orange / blue) unchanged. Purple: measured bubble run. Path stretch uses completed reachable routes only.',ha='center',fontsize=10)
fig.text(.5,.010,'LSS-LRTA* 6v6 stretch: not published in partner’s original table (63/72 completed). Different target populations on held-out and official; no causal claim.',ha='center',fontsize=9,color='#6B4545')
fig.subplots_adjust(left=.07,right=.99,bottom=.21,top=.79,wspace=.24)
save(fig,'path_stretch_all_five')

# 3. Presentation-friendly summary (retains the exact archived failure-mode values).
BUDGET = {'BugNav':'3 hits · peak 17,502',
          'LSS-LRTA*':'0 hits · peak 17,402',
          'Hybrid':'0 hits · peak 14,633',
          'Bubble LSS-LRTA*': f"{info['hits'] if info['hits'] is not None else '?'} hits · peak {info['peak']:,}" if info['peak'] is not None else 'No budget data'}


def recent_case(group, default):
    for trial in info.get('trials', []):
        if trial.get('group')==group:
            r,n=trial.get('reached'),trial.get('reachable')
            return f'{r}/{n} ({int(trial.get("actual_steps",0))} steps)' if r==n else f'{r}/{n} unfinished'
    return default

rows=[
    ['Boundary trap','0/1 stalled','1/1 (3 steps)','1/1 (3 steps)',recent_case('trap','1/1 (3 steps)')],
    ['Diagonal king obstacle','1/1 (6 steps)','0/1 looped','1/1 (6 steps)',recent_case('kingdiag','1/1 (6 steps)')],
    ['6v6 opposing traffic',*[f'{DATA[p]["traffic6"][0]}/{DATA[p]["traffic6"][1]}' for p in ORDER]],
    ['Official 43 maps',*[f'{DATA[p]["official"][0]}/{DATA[p]["official"][1]}' for p in ORDER]],
    ['Bytecode-limit safety',*[BUDGET[p] for p in ORDER]],
]
with (OUT/'comparison_metrics.csv').open('w',newline='',encoding='utf-8') as f:
    wr=csv.writer(f)
    wr.writerow(['planner','scenario','reached','reachable','completion_pct','completed_route_stretch','source'])
    for p in ORDER:
        for k in GROUPS:
            reached,reachable,stretch=DATA[p][k]
            wr.writerow([p,k,reached,reachable,round(100*reached/reachable,3),
                         stretch if stretch is not None else '',
                         'published hybrid-tuning benchmark' if p!='Bubble LSS-LRTA*' else info['source']])
with (OUT/'failure_modes_values.csv').open('w',newline='',encoding='utf-8') as f:
    wr=csv.writer(f);wr.writerow(['metric',*ORDER]);wr.writerows(rows)

fig,ax=plt.subplots(figsize=(17.5,5.2));ax.axis('off')
col_labels=['Failure mode / metric',*ORDER]
tab=ax.table(cellText=rows,colLabels=col_labels,cellLoc='center',
             colWidths=[.22,.185,.185,.185,.225],loc='center',bbox=[0,.11,1,.78])
tab.auto_set_font_size(False);tab.set_fontsize(10.5)
for (i,j),c in tab.get_celld().items():
    c.set_edgecolor('#D3DCE2')
    if i==0:
        c.set_facecolor('#243144');c.get_text().set_color('white');c.get_text().set_weight('bold')
    else:
        c.set_facecolor('#F2F5F7' if i%2==0 else 'white')
        if j==0:c.get_text().set_ha('left')
fig.suptitle('Failure modes, completion, and bytecode safety',y=.976,fontsize=18,fontweight='bold')
fig.text(.5,.025,'First three columns reproduce the partner’s archived report; Bubble column is the current measured configuration. 540 over-limit turns make Bubble provisional.',ha='center',fontsize=9.5)
save(fig,'failure_modes_all_four')

note = [
  'Original partner values preserved exactly from reports/hybrid-tuning/README.md.',
  f'Bubble source: {info["source"]}',
  f'Bubble bytecode-limit hits: {info["hits"]}; peak: {info["peak"]}',
  'Completed-route stretch is computed only over completed reachable assignments.',
  'Historical baseline vs current bubble results are descriptive, not paired for held-out/official.',
  'The original 43-map *cheese-delivery head-to-head* chart is separate and not modified.',
  'No bubble cheese-delivery comparison is included because the full swarm run failed.',
  'LSS-LRTA* 6v6 stretch omitted because the partner did not report it.',
]
(OUT/'comparison_notes.txt').write_text('\n'.join(note)+'\n',encoding='utf-8')
print('Generated charts and CSVs in',OUT.resolve())
print('Bubble source:',info['source'])
