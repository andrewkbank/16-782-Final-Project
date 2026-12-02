"""Plot archived hybrid benchmarks alongside newly measured bubble variants.

Requires matplotlib. Never substitutes fictional values for missing bubble runs.
Run from repository root after benchmark_tuning.mjs and benchmark_bubble_swarm.mjs.
"""
import csv
import json
import math
from pathlib import Path

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
import numpy as np

NAV_DIR=Path('analysis/bubble-comparison')
SWARM_DIR=Path('analysis/bubble-swarm/default')
ORIGINAL_SWARM=Path('analysis/cheese-fetch-swarm-all/summary.json')
OUT=Path('reports/bubble-comparison')
OUT.mkdir(parents=True,exist_ok=True)

# Archived values are directly from reports/hybrid-tuning/README.md on main.
# They must be labeled historical when the same-run controls have not been rerun.
BASE={
 'BugNav':{'held':(566,567,1.344),'concave':(8,8,1.135),'traffic':(32,32,2.111),'official':(721,743,1.435),'ma':(72,72,1.403)},
 'LSS-LRTA*':{'held':(559,567,1.204),'concave':(8,8,10.532),'traffic':(32,32,1.480),'official':(705,743,1.364),'ma':(63,72,None)},
 'Hybrid':{'held':(566,567,1.247),'concave':(8,8,1.135),'traffic':(32,32,1.500),'official':(728,743,1.363),'ma':(72,72,1.310)},
}
GROUPS={'held':('holdout-gen','Held-out (32 maps)'),
        'concave':('concave-escape','Concave U-traps (8 maps)'),
        'traffic':('traffic-opposed8','Opposing traffic (4v4)'),
        'official':('official-single','Official (43 maps, single agent)'),
        'ma':('ma-opposed12','Opposing traffic (6v6)')}
COLORS={'BugNav':'#df7989','LSS-LRTA*':'#e2a23b','Hybrid':'#5096b1',
        'Bubble RTAA*':'#43a77b','Bubble LSS-LRTA*':'#8567b3'}
PLANNERS={'Bubble RTAA*':'bubblertaa','Bubble LSS-LRTA*':'bubblelrta'}

records={name:dict(groups) for name,groups in BASE.items()}
extra={}
case_results={}
for name,key in PLANNERS.items():
    src=NAV_DIR/key/'summary.json'
    if not src.exists():
        print(f'NO MEASUREMENTS: {src} (skipping {name})')
        continue
    obj=json.loads(src.read_text(encoding='utf-8'))
    entry={}
    for group in obj.get('groups',[]):
        for k,(g,_) in GROUPS.items():
            if group['group']==g:
                entry[k]=(int(group['reached']),int(group['reachable']),group.get('stretch'))
    records[name]=entry
    extra[name]={'peak_bc':obj.get('peak_bc'),'bc_limit_hits':obj.get('bc_limit_hits'),
                 'matches':obj.get('total_matches')}
    case_results[name]={t['group']:t for t in obj.get('trials',[]) if t['group'] in ('trap','kingdiag')}

if not any(p in records for p in PLANNERS):
    raise SystemExit('No bubble navigation measurements found. Run benchmark_tuning.mjs first; no numbers were invented.')

plt.rcParams.update({'font.size':10,'axes.spines.top':False,'axes.spines.right':False,
                     'figure.facecolor':'white','savefig.facecolor':'white'})

# Source rows for tables/presentations.
with (OUT/'navigation_metrics.csv').open('w',newline='',encoding='utf-8') as f:
    wr=csv.writer(f);wr.writerow(['planner','test','reached','reachable','completion_pct','completed_route_stretch','peak_bc','limit_hits','data_source'])
    for p,entries in records.items():
        for k,(_,label) in GROUPS.items():
            if k not in entries:continue
            r,n,stretch=entries[k]
            wr.writerow([p,label,r,n,round(r/n*100,3) if n else '',round(stretch,4) if stretch is not None else '',
                         extra.get(p,{}).get('peak_bc',''),extra.get(p,{}).get('bc_limit_hits',''),
                         'current bubble measured' if p in PLANNERS else 'archived hybrid-tuning report'])

def label(ax,bar,value):
    if value is None:return
    ax.annotate(f'{value:.2f}×',(bar.get_x()+bar.get_width()/2,bar.get_height()),
                ha='center',va='bottom',fontsize=8,rotation=0,xytext=(0,2),textcoords='offset points')

# Split normal benchmarks from the enormous concave LRTA result so axes are honest.
names=list(records)
fig,axs=plt.subplots(1,2,figsize=(15,6.2),gridspec_kw={'width_ratios':[3,1.3]})
normal=['held','traffic','official'];x=np.arange(len(normal));w=.76/len(names)
for j,p in enumerate(names):
    vals=[records[p].get(k,(0,0,None))[2] or 0 for k in normal]
    b=axs[0].bar(x-.38+(j+.5)*w,vals,w,color=COLORS[p],label=p)
    for bb,k,v in zip(b,normal,vals):
        if k in records[p] and v:label(axs[0],bb,v)
axs[0].axhline(1,color='#777',ls='--',lw=1)
axs[0].set_xticks(x,[GROUPS[k][1] for k in normal]);axs[0].set_ylabel('Completed-route path stretch (lower = better)')
axs[0].set_ylim(0,max(2.5,max([records[p].get(k,(0,0,0))[2] or 0 for p in names for k in normal]))+.5)
axs[0].grid(axis='y',alpha=.2);axs[0].set_axisbelow(True)
axs[0].legend(ncol=3,loc='upper center',bbox_to_anchor=(.5,1.18),frameon=False,fontsize=9)
axs[0].set_title('Core navigation benchmarks',fontweight='bold')
for j,p in enumerate(names):
    val=records[p].get('concave',(0,0,None))[2]
    if val is None:continue
    b=axs[1].bar(j,val,color=COLORS[p],width=.7)
    label(axs[1],b[0],val)
axs[1].axhline(1,color='#777',ls='--',lw=1)
axs[1].set_xticks(np.arange(len(names)),[s.replace('Bubble ','B. ').replace('LSS-','') for s in names],rotation=35,ha='right')
axs[1].set_ylim(0, max(12,max((records[p].get('concave',(0,0,0))[2] or 0 for p in names)))+1)
axs[1].set_title('Concave U-traps (8 maps)',fontweight='bold')
axs[1].grid(axis='y',alpha=.2);axs[1].set_axisbelow(True)
fig.suptitle('Hybrid vs bubble-penalized RTAA* / LSS-LRTA*',fontsize=16,fontweight='bold')
fig.text(.5,.015,'Archived BugNav/LSS-LRTA*/Hybrid values from reports/hybrid-tuning/README.md; bubble values measured from this checkout.\nPath stretch covers COMPLETED routes only. Compare completion rates before drawing conclusions.',ha='center',fontsize=9)
fig.tight_layout(rect=(0,.07,1,.93))
fig.savefig(OUT/'core_navigation.png',dpi=170);fig.savefig(OUT/'core_navigation.svg');plt.close(fig)

fig,ax=plt.subplots(figsize=(15,6))
keys=['held','concave','traffic','official','ma'];x=np.arange(len(keys));w=.78/len(names)
for j,p in enumerate(names):
    vals=[]
    for k in keys:
        r,n,_=records[p].get(k,(0,0,None));vals.append(100*r/n if n else 0)
    bars=ax.bar(x-.39+(j+.5)*w,vals,w,color=COLORS[p],label=p)
    for bar,k in zip(bars,keys):
        if k in records[p]:
            r,n,_=records[p][k]
            ax.annotate(f'{r}/{n}',(bar.get_x()+bar.get_width()/2,bar.get_height()),
                        ha='center',va='bottom',fontsize=7,rotation=90,xytext=(0,2),textcoords='offset points')
ax.set_xticks(x,[GROUPS[k][1] for k in keys]);ax.set_ylim(0,117)
ax.set_ylabel('Reachable targets completed (%)')
ax.set_title('Completion must be read alongside path stretch',fontweight='bold')
ax.legend(ncol=3,loc='upper center',bbox_to_anchor=(.5,1.20),frameon=False)
ax.grid(axis='y',alpha=.2);ax.set_axisbelow(True)
fig.tight_layout(rect=(0,.03,1,.88))
fig.savefig(OUT/'completion.png',dpi=170);fig.savefig(OUT/'completion.svg');plt.close(fig)

# Recreate the slide's failure-mode table with new measured bubble columns.
# Existing three planners use the published snapshot rather than invented reruns.
def fmt_case(p,kind):
    if p in PLANNERS:
        trial=case_results.get(p,{}).get(kind)
        if not trial:return 'Not run'
        n=int(trial['reachable']);r=int(trial['reached'])
        if r==n and r>0:return f"{r}/{n} ({int(trial['actual_steps'])} steps)"
        return f"{r}/{n} unfinished"
    known={
      'trap':{'BugNav':'0/1 stalls','LSS-LRTA*':'1/1 (3 steps)','Hybrid':'1/1 (3 steps)'},
      'kingdiag':{'BugNav':'1/1 (6 steps)','LSS-LRTA*':'0/1 loops','Hybrid':'1/1 (6 steps)'},
    }
    return known[kind][p]
def fmt_group(p,key):
    if key not in records[p]:return 'Not run'
    r,n,stretch=records[p][key]
    return f'{r}/{n} ({100*r/n:.1f}%)' if n else 'N/A'
def fmt_budget(p):
    if p in extra:return f"{extra[p]['bc_limit_hits']} hits (peak {extra[p]['peak_bc']})"
    return {'BugNav':'3 hits (17,502)','LSS-LRTA*':'0 hits (17,402)','Hybrid':'0 hits (14,633)'}[p]
rows=[
 ('Static boundary trap',lambda p:fmt_case(p,'trap')),
 ('Diagonal king obstacle',lambda p:fmt_case(p,'kingdiag')),
 ('Multi-agent opposed 12 (6v6)',lambda p:fmt_group(p,'ma')),
 ('Official 43 completion',lambda p:fmt_group(p,'official')),
 ('Bytecode-limit safety',fmt_budget),
]
with (OUT/'failure_modes.csv').open('w',newline='',encoding='utf-8') as f:
    wr=csv.writer(f);wr.writerow(['test',*names]);
    for label,fn in rows:wr.writerow([label,*[fn(p) for p in names]])
fig,ax=plt.subplots(figsize=(15.8,4.3));ax.axis('off')
cell_text=[[label,*[fn(p) for p in names]] for label,fn in rows]
colwidth=[.23]+[.77/len(names)]*len(names)
tb=ax.table(cellText=cell_text,colLabels=['Failure mode / test',*names],cellLoc='center',
            loc='center',colWidths=colwidth,bbox=[0,.08,1,.77])
tb.auto_set_font_size(False);tb.set_fontsize(9)
for (i,j),cell in tb.get_celld().items():
    cell.set_edgecolor('#d6dde2')
    if i==0:
        cell.set_facecolor('#202b40');cell.get_text().set_color('white');cell.get_text().set_weight('bold')
    elif i%2==0:cell.set_facecolor('#f4f6f7')
    if j==0 and i>0:cell.get_text().set_ha('left')
ax.set_title('Failure modes, completion and bytecode safety',fontsize=15,fontweight='bold',pad=8)
fig.text(.5,.02,'Archived columns: reports/hybrid-tuning/README.md. Bubble columns: newly measured summary.json. No multi-agent completeness claim.',
         ha='center',fontsize=9)
fig.savefig(OUT/'failure_modes.png',dpi=170,bbox_inches='tight');fig.savefig(OUT/'failure_modes.svg',bbox_inches='tight');plt.close(fig)

# 43-map H2H percentage improvement: same orientation as original slide.
if SWARM_DIR.exists() and (SWARM_DIR/'summary.json').exists():
    bubble=json.loads((SWARM_DIR/'summary.json').read_text(encoding='utf-8'))
    orig=json.loads(ORIGINAL_SWARM.read_text(encoding='utf-8')) if ORIGINAL_SWARM.exists() else None
    hybridMap={r['map']:r for r in orig['per_map']} if orig else {}
    rows=[]
    for r in bubble['per_map']:
        h=hybridMap.get(r['map'])
        rows.append((r['map'],h.get('h2h_pct') if h else None,
                     r.get('bubblertaa_h2h_pct'),r.get('bubblelrta_h2h_pct')))
    rows.sort(key=lambda r:(r[1] if r[1] is not None else r[2] if r[2] is not None else 0),reverse=True)
    with (OUT/'swarm_h2h_comparison.csv').open('w',newline='',encoding='utf-8') as f:
        wr=csv.writer(f);wr.writerow(['map','hybrid_vs_bugnav_pct','bubble_rtaa_vs_bugnav_pct','bubble_lrta_vs_bugnav_pct']);wr.writerows(rows)
    labels=['Hybrid','Bubble RTAA*','Bubble LSS-LRTA*'];cols=[1,2,3];avail=[(s,c) for s,c in zip(labels,cols) if any(row[c] is not None for row in rows)]
    fig,ax=plt.subplots(figsize=(14,max(9,len(rows)*.40+2.0)))
    y=np.arange(len(rows));w=.78/max(1,len(avail));
    for j,(name,col) in enumerate(avail):
        vals=[row[col] if row[col] is not None else 0 for row in rows]
        ax.barh(y-.39+(j+.5)*w,vals,height=w*.91,color=COLORS[name],label=name)
    ax.set_yticks(y,[r[0] for r in rows],fontsize=8);ax.invert_yaxis();ax.axvline(0,color='#666',lw=1)
    ax.set_xlabel('Cheese delivered vs same-match BugNav (%) — higher is better')
    ax.set_title(f'Official maps: head-to-head cheese delivery ({len(rows)} paired maps)',fontweight='bold',fontsize=15)
    ax.legend(loc='lower right',frameon=False)
    ax.grid(axis='x',alpha=.18);ax.set_axisbelow(True)
    if not orig:
        ax.text(.99,.01,'Hybrid per-map baseline not found. Run node tools/benchmark_cheesefetch_swarm_all.mjs to add it.',
                transform=ax.transAxes,ha='right',va='bottom',fontsize=9,color='#7c3030')
    fig.tight_layout()
    fig.savefig(OUT/'official_swarm_h2h.png',dpi=170)
    fig.savefig(OUT/'official_swarm_h2h.svg');plt.close(fig)
    print('Wrote official_swarm_h2h.png/svg and swarm_h2h_comparison.csv')
else:
    print('No bubble swarm results found. Navigation-only plots created.')
print(f'Charts and CSVs: {OUT.resolve()}')
