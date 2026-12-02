"""Plot measured Bubble LSS-LRTA* vs unchanged BugNav across 43 official maps.

Uses only the paired cheese totals recorded by benchmark_bubble_swarm_lrta_debug.mjs.
Won't produce a '43 map' chart from incomplete or historical-only data.
"""
import argparse
import csv
import json
from pathlib import Path

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
import numpy as np

p = argparse.ArgumentParser()
p.add_argument('--tag', default='bubblelrta-fixed-214')
args = p.parse_args()
root = Path('analysis/bubble-swarm') / args.tag
source = root / 'summary.json'
if not source.exists():
    raise SystemExit(f'Missing {source}. Run the 43-map bubble swarm benchmark first.')
data = json.loads(source.read_text(encoding='utf-8'))
rows = data.get('per_map', [])
if data.get('maps') != 43 or len(rows) != 43 or len({r['map'] for r in rows}) != 43:
    raise SystemExit(f'Refusing to label partial results as 43 official maps: got {len(rows)}.')
if data.get('total_matches', 0) < 43:
    raise SystemExit('Benchmark summary has fewer than 43 matches.')

values = []
for r in rows:
    try:
        a = int(r['bubblelrta_cheese'])
        b = int(r['bubblelrta_bugnav_cheese'])
        pct = (100 * (a - b) / b) if b else None
    except (KeyError, ValueError, TypeError):
        raise SystemExit(f'Missing/incomplete pair: {r}')
    values.append({'map':r['map'], 'bubble_cheese':a, 'bugnav_cheese':b,
                   'diff_pct':pct, 'bubble_rats':r.get('bubblelrta_rats'),
                   'bugnav_rats':r.get('bubblelrta_bugnav_rats')})

values.sort(key=lambda r: r['diff_pct'] if r['diff_pct'] is not None else float('-inf'), reverse=True)
wins=sum(r['bubble_cheese']>r['bugnav_cheese'] for r in values)
losses=sum(r['bubble_cheese']<r['bugnav_cheese'] for r in values)
ties=43-wins-losses
sum_a=sum(r['bubble_cheese'] for r in values)
sum_b=sum(r['bugnav_cheese'] for r in values)
ratio=100*(sum_a/sum_b-1) if sum_b else None

out=Path('reports/bubble-vs-bugnav')
out.mkdir(parents=True,exist_ok=True)
with (out/'per_map.csv').open('w',newline='',encoding='utf-8') as f:
    w=csv.DictWriter(f,fieldnames=values[0].keys());w.writeheader();w.writerows(values)

plt.rcParams.update({'font.family':'DejaVu Sans','font.size':10,'axes.spines.top':False,
                     'axes.spines.right':False,'savefig.facecolor':'white'})
fig,ax=plt.subplots(figsize=(10.5,15.2))
y=np.arange(43)
colors=['#99A1AA' if r['diff_pct'] is None else '#4F98B0' if r['diff_pct']>=0 else '#CB4465' for r in values]
ax.barh(y,[r['diff_pct'] or 0 for r in values],height=.77,color=colors)
ax.axvline(0,color='#333b46',lw=1.3)
ax.set_yticks(y,[r['map'] for r in values],fontsize=8.2)
ax.invert_yaxis()
ax.set_xlabel('Bubble LSS-LRTA* cheese delivered vs BugNav (% difference, head-to-head)')
ax.set_title('Bubble LSS-LRTA* vs BugNav | 43 official Battlecode maps',
             fontsize=14,fontweight='bold',pad=18)
ax.grid(axis='x',alpha=.17,linestyle='--');ax.set_axisbelow(True)
valid_pct=[r['diff_pct'] for r in values if r['diff_pct'] is not None]
if not valid_pct: raise SystemExit('Cannot plot percentage changes: BugNav delivered zero cheese on all maps.')
ax.set_xlim(min(-4,min(valid_pct)*1.22),max(4,max(valid_pct)*1.22))
for idx,r in enumerate(values):
    if r['diff_pct'] is None:
        ax.annotate('N/A: BugNav delivered 0', (0,idx),xytext=(4,0),textcoords='offset points',
                    ha='left',va='center',fontsize=7.4)
    elif idx < 5 or idx >= 38:
        val=r['diff_pct']; ax.annotate(f'{val:+.1f}%',(val,idx),xytext=(4 if val>=0 else -4,0),
                     textcoords='offset points',ha='left' if val>=0 else 'right',
                     va='center',fontsize=7.7,weight='bold')
summary=(f'Head-to-head map wins: {wins}/43 Bubble, {losses}/43 BugNav, {ties} ties   |   '
         f'Total cheese: {sum_a:,} Bubble / {sum_b:,} BugNav   |   '+
         (f'{ratio:+.2f}% aggregate' if ratio is not None else 'aggregate % N/A'))
fig.text(.50,.035,summary,ha='center',fontsize=9.5,bbox={'boxstyle':'round,pad=.35',
         'facecolor':'#F2F6F8','edgecolor':'#C8D6DC'})
fig.text(.50,.013,'All values are from the same 43 head-to-head matches (Bubble Team A, BugNav Team B).\n'
                 'Unchanged BugNav planner; results cannot be combined with historical Hybrid-vs-BugNav matches as paired data.',
         ha='center',fontsize=8,color='#53616a')
fig.subplots_adjust(left=.27,right=.95,top=.95,bottom=.095)
for ext in ['png','svg']:
    fig.savefig(out/f'bubble_vs_bugnav_43_maps.{ext}',dpi=190)
plt.close(fig)
(out/'summary.txt').write_text(summary+'\n'+f'Run tag: {args.tag}\n',encoding='utf-8')
print(summary)
print('Charts and CSV:',out.resolve())
