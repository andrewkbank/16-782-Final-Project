"""Static scientific figures for the fresh hybrid run; reads measured CSV/JSON only."""
import sys, json, csv, os
from pathlib import Path
sys.path.insert(0, str(Path('build/plot-deps').resolve()))
os.environ.setdefault('MPLCONFIGDIR', str(Path('build/matplotlib-cache').resolve()))
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.patches import Rectangle
from matplotlib.colors import LinearSegmentedColormap
import numpy as np

root = Path(sys.argv[1] if len(sys.argv) > 1 else 'reports/hybrid-rerun-2026-11-21')
summary = json.loads((root/'summary.json').read_text())
routes = json.loads((root/'routes.json').read_text())
trials = list(csv.DictReader((root/'trials.csv').open()))
blue, orange, red, gray = '#2378a8', '#d98b24', '#b74646', '#69777e'
plt.rcParams.update({'font.family':'DejaVu Sans','font.size':11,'axes.spines.top':False,
    'axes.spines.right':False,'axes.titleweight':'normal','figure.facecolor':'white','savefig.facecolor':'white'})

def save(fig, name):
    fig.savefig(root/f'{name}.png', dpi=170, bbox_inches='tight')
    fig.savefig(root/f'{name}.svg', bbox_inches='tight')
    plt.close(fig)

fig, axs = plt.subplots(2,2,figsize=(14,10),layout='constrained')
fig.suptitle('Hybrid navigation · fresh rerun across 83 matches',fontsize=19)
families=summary['families']; names=[f['family'] for f in families]
ax=axs[0,0]
done=[f['reached'] for f in families]; fail=[f['reachable']-f['reached'] for f in families]
ax.barh(names,done,color=blue,label='Reached');ax.barh(names,fail,left=done,color=red,label='Reachable, unfinished')
for i,f in enumerate(families):ax.text(f['reachable']+1,i,f"{f['reached']}/{f['reachable']}",va='center')
ax.set_xlim(0,190);ax.invert_yaxis();ax.set_xlabel('Reachable assignments (200-round windows)')
ax.set_title('A  Completion: 683 / 702 reachable goals',loc='left')
ax.set_ylim(5.2,-.6);ax.legend(loc='lower left',fontsize=9,ncol=2,frameon=False)
ax=axs[0,1]
ax.barh(names,[f['stretch'] for f in families],color=blue)
for i,f in enumerate(families):ax.text(f['stretch']+.025,i,f"{f['stretch']:.3f}×",va='center')
ax.axvline(1,color=gray,linestyle='--',linewidth=1);ax.set_xlim(0,2.25);ax.invert_yaxis()
ax.set_xlabel('Total moves / static optimal moves · completed routes only')
ax.set_title('B  Detours concentrate in combs and spirals',loc='left')
ax=axs[1,0]
esc=[t for t in trials if t['group']=='escape']; y=np.arange(len(esc))
labels=[t['map'].replace('Concave','').split('_')[1].replace('WideU','U ').replace('Bottle','Bottle ').replace('CombBays','Comb ').replace('Open','Open ') for t in esc]
ax.barh(y-.17,[int(t['optimal_steps']) for t in esc],height=.32,color='#a8b9be',label='Static BFS optimum')
ax.barh(y+.17,[int(t['actual_steps']) for t in esc],height=.32,color=blue,label='Hybrid')
for i,t in enumerate(esc):ax.text(int(t['actual_steps'])+1,i+.17,t['actual_steps'],va='center',fontsize=10)
ax.set_yticks(y,labels);ax.invert_yaxis();ax.set_xlim(0,135);ax.set_xlabel('Movement steps')
ax.set_title('C  Every fresh escape and open control completed',loc='left');ax.legend(loc='lower right',fontsize=9)
ax=axs[1,1]
modes=['solo','solob','platoon8','opposed2','opposed8']; maps=['Traffic01_SingleLane','Traffic02_PassingBays','Traffic03_Width3','Traffic04_Width5']
matrix=np.array([[float(next(t['last_arrival_elapsed'] for t in trials if t['group']=='traffic' and t['map']==m and t['bot']=='traffichybrid'+mode)) for m in maps] for mode in modes])
ax.imshow(matrix,cmap='Blues',vmin=0,vmax=max(80,matrix.max()),aspect='auto')
for i in range(5):
    for j in range(4):ax.text(j,i,f'{matrix[i,j]:.0f}',ha='center',va='center',color='white' if matrix[i,j]>50 else '#152c36')
ax.set_xticks(range(4),['1 lane','Passing bays','3 lanes','5 lanes']);ax.set_yticks(range(5),['Solo →','Solo ←','8 following','2 opposing','8 opposing'])
ax.set_title('D  Traffic: rounds until every robot arrives',loc='left');ax.set_xlabel('All 80 traffic trips completed; darker = longer')
fig.supxlabel('Current planner, including known king-cycle bug. Wall/king-footprint goals are invalid, not reachable failures.\nStatic BFS ignores moving robots; completed-route metrics exclude unfinished assignments.',fontsize=10)
save(fig,'overview')

fig,axs=plt.subplots(1,2,figsize=(14,7),layout='constrained')
suite=[t for t in trials if t['group']=='suite']
completion=np.array([float(t['completion']) for t in suite]).reshape(8,5)
stretch=np.array([float(t['stretch']) for t in suite]).reshape(8,5)
for ax,data,title,cmap,vmin,vmax in [(axs[0],completion,'Reachable completion · reached / assigned','Blues',.5,1),(axs[1],stretch,'Completed-route stretch · lower is better','YlOrBr',1,3)]:
    im=ax.imshow(data,cmap=cmap,vmin=vmin,vmax=vmax,aspect='auto')
    for i in range(8):
        for j in range(5):
            t=suite[i*5+j]
            label=f"{i*5+j+1:02d}: {t['reached']}/{t['reachable']}" if ax is axs[0] else f"{i*5+j+1:02d}: {float(t['stretch']):.2f}×"
            color='white' if (ax is axs[0] and data[i,j]>.88) or (ax is axs[1] and data[i,j]>2.4) else '#17252b'
            ax.text(j,i,label,ha='center',va='center',color=color,fontsize=10)
    ax.set_xticks(range(5),names,rotation=20);ax.set_yticks(range(8),[f'Maps {i*5+1:02d}–{i*5+5:02d}' for i in range(8)])
    ax.set_title(title,loc='left');fig.colorbar(im,ax=ax,shrink=.65)
fig.suptitle('All 40 path-suite maps',fontsize=19)
fig.supxlabel('Cell labels identify the map number. 85 wall goals and 13 king-footprint goals are excluded from reachable counts.\nStretch is measured only on completed routes; consult completion alongside it.',fontsize=10)
save(fig,'path-suite')

fig,axs=plt.subplots(2,3,figsize=(14,9),layout='constrained')
specs=[('obstruction','kingdiagonalhybridrepro',None,'Reachable goal: king cycle persists'),
       ('trap','hybridcounterexample',None,'Boundary trap: solved in 3 moves'),
       ('escape','concavehybridbench','Concave04_WideU56','Large U: 102 moves / 92 optimal'),
       ('escape','concavehybridbench','Concave06_CombBays56','Large comb: 92 moves / 87 optimal'),
       ('traffic','traffichybridopposed8','Traffic01_SingleLane','Eight opposing robots: 66 rounds'),
       ('obstruction','wallgoalhybridrepro',None,'Wall goal: physically unreachable')]
for ax,(group,bot,mapname,title) in zip(axs.flat,specs):
    case=next(c for c in routes['cases'] if c['group']==group and c['bot']==bot and (mapname is None or c['map']==mapname))
    m=routes['maps'][case['map']]; w=m['width']
    episodes=case['episodes'] if group=='traffic' else case['episodes'][:1]
    points=[p for e in episodes for p in e['path']]+[e['goal'] for e in episodes]
    if group=='escape':bounds=(-.5,w-.5,-.5,m['height']-.5)
    else:bounds=(max(-.5,min(p[0] for p in points)-2.5),min(w-.5,max(p[0] for p in points)+2.5),max(-.5,min(p[1] for p in points)-2.5),min(m['height']-.5,max(p[1] for p in points)+2.5))
    for indices,color in [(m['walls']+m['dirt'],'#cbd2d5'),(m['kings'],'#69777e')]:
        for p in indices:ax.add_patch(Rectangle((p%w-.5,p//w-.5),1,1,facecolor=color,edgecolor='none'))
    for i,e in enumerate(episodes):
        if e['bfs'] and group!='traffic':ax.plot(*zip(*e['bfs']),color=orange,linestyle='--',linewidth=2,label='Static optimum',zorder=3)
        ax.plot(*zip(*e['path']),color=blue if group!='traffic' else plt.cm.tab10(i),linewidth=1.7,alpha=.85,label='Actual path' if i==0 else None,zorder=4)
        ax.scatter(*e['start'],marker='o',s=40,facecolors='white',edgecolors=blue,zorder=5)
        ax.scatter(*e['goal'],marker='*',s=100,color=red,zorder=6)
    ax.set(xlim=bounds[:2],ylim=bounds[2:],xlabel='x (tiles)',ylabel='y (tiles)');ax.set_aspect('equal');ax.set_title(title,loc='left',fontsize=11)
    if group=='obstruction' and bot=='kingdiagonalhybridrepro':ax.annotate('2-cell cycle',xy=(2.5,5),xytext=(3.5,3.5),arrowprops={'arrowstyle':'->','color':red},color=red,fontsize=10)
fig.suptitle('What the recorded routes look like',fontsize=19)
fig.supxlabel('Colored lines: actual routes · dashed orange: static optimum · dark gray: king footprint · open circle: start · star: goal\nThe king cycle runs through round 2,000. The wall-goal case has no valid static route.',fontsize=10)
save(fig,'stress-routes')
print('Wrote overview, path-suite, and stress-routes in PNG and SVG.')
