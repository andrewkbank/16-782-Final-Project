import fs from 'node:fs';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';

const [input='analysis/hybrid-rerun-2026-11-21', output='reports/hybrid-rerun-2026-11-21'] = process.argv.slice(2);
const manifest=JSON.parse(fs.readFileSync(`${input}/run-manifest.json`,'utf8'));
const maps=JSON.parse(fs.readFileSync(`${output}/maps.json`,'utf8'));
function csv(file) { const [h,...lines]=fs.readFileSync(file,'utf8').trim().split(/\r?\n/); const keys=h.split(','); return lines.map(l=>Object.fromEntries(l.split(',').map((v,i)=>[keys[i],v]))); }
function write(name,rows) { const keys=Object.keys(rows[0]); fs.writeFileSync(`${output}/${name}`,keys.join(',')+'\n'+rows.map(r=>keys.map(k=>r[k]??'').join(',')).join('\n')+'\n'); }
function bfs(map,start,goal) {
  const w=map.width,h=map.height, s=start[1]*w+start[0],g=goal[1]*w+goal[0];
  const blocked=new Set([...map.walls,...map.dirt,...map.kings]);
  if(blocked.has(g)&&s!==g)return null;
  const parent=new Int32Array(w*h).fill(-1), q=[s];parent[s]=s;
  for(let i=0;i<q.length;i++){const c=q[i]; if(c===g){const route=[c];while(route.at(-1)!==s)route.push(parent[route.at(-1)]);return route.reverse().map(p=>[p%w,Math.floor(p/w)]);}
    for(let dx=-1;dx<=1;dx++)for(let dy=-1;dy<=1;dy++){const x=c%w+dx,y=Math.floor(c/w)+dy,n=y*w+x;if((dx||dy)&&x>=0&&y>=0&&x<w&&y<h&&!blocked.has(n)&&parent[n]<0){parent[n]=c;q.push(n);}}
  } return null;
}
const episodes=[],trials=[],cases=[]; let allTurns=0,peak=0;
for(const job of manifest){
  const dir=`${input}/${job.Group}/${job.Bot}/${job.Map}`, map=maps[job.Map];
  const rows=csv(`${dir}/path-summary.csv`), trace=csv(`${dir}/path-trace.csv`), log=fs.readFileSync(`${dir}/run.log`,'utf8');
  assert(!/Exception|timed out|Illegal action|StackOverflowError|OutOfMemoryError/.test(log),dir);
  assert(trace.length>0); const horizon=job.Group==='traffic'?600:2000;
  const last=new Map(); for(const t of trace){assert(+t.bytecodes_used<17500,dir);peak=Math.max(peak,+t.bytecodes_used);last.set(t.robot_id,+t.round);}
  assert([...last.values()].every(r=>r>=horizon),`Short replay ${dir}`);allTurns+=trace.length;
  const c={id:`${job.Group}/${job.Bot}/${job.Map}`,group:job.Group,map:job.Map,bot:job.Bot,episodes:[]};
  let waits=0,revisits=0;
  for(const r of rows){
    const start=[+r.start_x,+r.start_y],goal=[+r.target_x,+r.target_y], optimal=bfs(map,start,goal);
    assert.equal(optimal===null?'':String(optimal.length-1),r.optimal_steps,`${dir} BFS mismatch`);
    const tile=goal[1]*map.width+goal[0];
    const classification=optimal?'reachable':map.walls.includes(tile)?'wall':map.dirt.includes(tile)?'dirt':map.kings.includes(tile)?'king_footprint':'disconnected';
    const active=trace.filter(t=>t.robot_id===r.robot_id&&+t.round>=+r.assignment_round&&+t.round<=+r.finish_round);
    assert.equal(active.length,+r.finish_round-+r.assignment_round+1,`Missing frames ${dir}`);
    let moves=0, idle=0, repeats=0; const seen=new Set();
    const path=active.map(t=>[+t.x,+t.y]);
    for(let i=0;i<path.length;i++){const [x,y]=path[i],key=y*map.width+x;
      assert(!map.walls.includes(key)&&!map.kings.includes(key),`Illegal footprint ${dir}`);
      if(i){const [px,py]=path[i-1]; assert(Math.abs(x-px)<=1&&Math.abs(y-py)<=1);
        if(x===px&&y===py)idle++;else{moves++;if(seen.has(key))repeats++;}}
      seen.add(key);
    }
    assert.equal(moves,+r.actual_steps,dir); waits+=idle;revisits+=repeats;
    const e={group:job.Group,map:job.Map,bot:job.Bot,classification,...r};episodes.push(e);
    c.episodes.push({robot:+r.robot_id,round:+r.assignment_round,finish:+r.finish_round,status:r.status,classification,
      moves,optimal:optimal?optimal.length-1:null,waits:idle,revisits:repeats,start,goal,path,bfs:optimal});
  }
  const done=rows.filter(r=>r.status==='reached'), reachable=rows.filter(r=>r.optimal_steps!=='');
  const sum=(rs,k)=>rs.reduce((s,r)=>s+ +r[k],0);
  trials.push({group:job.Group,map:job.Map,bot:job.Bot,assignments:rows.length,reachable:reachable.length,reached:done.length,
    invalid:rows.length-reachable.length,failed_reachable:reachable.length-done.length,
    actual_steps:sum(done,'actual_steps'),optimal_steps:sum(done,'optimal_steps'),
    stretch:sum(done,'optimal_steps')?sum(done,'actual_steps')/sum(done,'optimal_steps'):'',
    completion:reachable.length?done.length/reachable.length:'',
    last_arrival_elapsed:done.length===rows.length?Math.max(...done.map(r=>+r.finish_round))-Math.min(...rows.map(r=>+r.assignment_round)):'',
    waits,revisits,peak_bytecodes:trace.reduce((p,t)=>Math.max(p,+t.bytecodes_used),0),turns:trace.length,
    total_active_bytecodes:sum(rows,'total_bytecodes'),active_turns:sum(rows,'observed_turns')});
  cases.push(c);
}
const sum=(rs,k)=>rs.reduce((s,r)=>s+ +r[k],0);
const groups=[...new Set(trials.map(t=>t.group))].map(group=>{
  const ts=trials.filter(t=>t.group===group);return {group,matches:ts.length,assignments:sum(ts,'assignments'),reachable:sum(ts,'reachable'),
    reached:sum(ts,'reached'),invalid:sum(ts,'invalid'),failed_reachable:sum(ts,'failed_reachable'),
    stretch:sum(ts,'optimal_steps')?sum(ts,'actual_steps')/sum(ts,'optimal_steps'):null,
    peak_bytecodes:Math.max(...ts.map(t=>t.peak_bytecodes)),active_bytecodes_per_turn:sum(ts,'total_active_bytecodes')/sum(ts,'active_turns')};
});
const families=['Staggered','Rooms','Rings','Combs','Spirals'].map(family=>{const ts=trials.filter(t=>t.group==='suite'&&t.map.endsWith('_'+family));return {family,reached:sum(ts,'reached'),reachable:sum(ts,'reachable'),invalid:sum(ts,'invalid'),stretch:sum(ts,'actual_steps')/sum(ts,'optimal_steps')};});
const summary={matches:trials.length,observed_turns:allTurns,peak_bytecodes:peak,groups,families};
write('trials.csv',trials);write('episodes.csv',episodes);write('aggregate.csv',groups);
fs.writeFileSync(`${output}/summary.json`,JSON.stringify(summary,null,2)+'\n');
fs.writeFileSync(`${output}/routes.json`,JSON.stringify({maps,cases})+'\n');
const sources=['src/hybrid/HybridNavigator.java','src/hybrid/GuidedBugNav.java','src/lrta/LearningRealTimeAStar.java',
  'src/hybridbench/RobotPlayer.java','src/concavehybridbench/RobotPlayer.java','src/navigationrepro/NavigationRepro.java',
  'src/trafficbench/TrafficTrial.java','tools/benchmark_hybrid_rerun.ps1','tools/analyze_hybrid_rerun.mjs',
  'test/pathanalysis/ExportNavigationMaps.java','test/pathanalysis/PathPerformanceAnalyzer.java',
  ...new Set(manifest.map(j=>`maps/${j.Map}.map26`))];
fs.writeFileSync(`${output}/provenance.json`,JSON.stringify({generated_at:new Date().toISOString(),...summary,
  sha256:Object.fromEntries(sources.map(p=>[p,createHash('sha256').update(fs.readFileSync(p)).digest('hex')]))},null,2));
console.log(JSON.stringify(summary,null,2));
