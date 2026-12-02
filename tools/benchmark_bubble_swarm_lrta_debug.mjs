#!/usr/bin/env node
/**
 * Bubble LRTA-only extension of tools/benchmark_cheesefetch_swarm_all.mjs, using its exact
 * progressive-spawn rules, Java engine options, and DELIVERY/KING_STAT scoring.
 * Never rewrites the existing 129-match Hybrid-vs-BugNav baseline.
 *
 * Example: node tools/benchmark_bubble_swarm_lrta_only.mjs --tag bubblelrta --workers 3 --resume
 * Smoke:   node tools/benchmark_bubble_swarm_lrta_only.mjs --tag smoke --limit 2 --workers 2
 */
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {spawn} from 'node:child_process';

const args=process.argv.slice(2);
const option=(name,def)=>{const i=args.indexOf(`--${name}`);return i<0?def:args[i+1]};
const flag=name=>args.includes(`--${name}`);
const tag=option('tag','default');
if(!/^[a-zA-Z0-9_-]+$/.test(tag)) throw new Error('tag may only contain letters, numbers, _ and -');
const workers=Number(option('workers','3'));
const limit=Number(option('limit','0'));
if(!Number.isInteger(workers)||workers<1||workers>12||!Number.isInteger(limit)||limit<0) throw new Error('Invalid worker count or limit');
const mapOnly=option('map','');
const maps=fs.readFileSync('maps/official-suite-maps.txt','utf8').trim().split(/\r?\n/).map(x=>x.trim()).filter(Boolean).filter(x=>!mapOnly || x===mapOnly).slice(0,limit||undefined);
if(!maps.length) throw new Error('No matching map. Check --map and maps/official-suite-maps.txt');
const engineVersion=fs.readFileSync('engine_version.txt','utf8').trim();
const classesDir=path.resolve('build/classes');
const jar=path.resolve(`build/battlecode26-java-${engineVersion}.jar`);
if(!fs.existsSync(jar)||!fs.existsSync(classesDir)){
  throw new Error(`Run .\\gradlew.bat test and ensure ${jar} exists. Follow README if missing.`);
}
const cp=`${classesDir}${process.platform==='win32'?';':':'}${jar}`;
const outDir=path.resolve(`analysis/bubble-swarm/${tag}`);
const jobDir=path.join(outDir,'jobs');
const replayDir=path.join(outDir,'replays');
fs.mkdirSync(jobDir,{recursive:true});fs.mkdirSync(replayDir,{recursive:true});
const commonJvm=[
 '--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED',
 '--add-opens=java.base/jdk.internal.math=ALL-UNNAMED',
 '--add-opens=java.base/jdk.internal.util=ALL-UNNAMED',
 '--add-opens=java.base/jdk.internal.access=ALL-UNNAMED',
 '--add-opens=java.base/sun.security.action=ALL-UNNAMED',
 '-Dbc.server.wait-for-client=false','-Dbc.server.websocket=false','-Dbc.server.mode=headless',
 '-Dbc.server.map-path=maps','-Dbc.server.robot-player-to-system-out=true','-Dbc.server.debug=false',
 '-Dbc.engine.debug-methods=false','-Dbc.engine.enable-profiler=false','-Dbc.engine.show-indicators=false',
 '-Dbc.game.team-a.language=java','-Dbc.game.team-b.language=java',
 `-Dbc.game.team-a.url=${classesDir}`,`-Dbc.game.team-b.url=${classesDir}`,
 '-Dbc.server.validate-maps=true','-Dbc.server.alternate-order=false',
];
const sources=[
  'engine_version.txt','src/cheesefetch/CheeseFetcher.java','src/bubble/VisitBubble.java',
  'src/lrta/LearningRealTimeAStar.java',
];
const hash=crypto.createHash('sha256');
for(const p of sources){hash.update(p);hash.update(fs.readFileSync(p));}
const codeHash=hash.digest('hex');
const jobs=[];
for(const map of maps){
  for(const p of ['bubblelrta']){
    const bot=`cheesefetch${p}`;
    jobs.push({kind:`h2h-${p}-bugnav`,map,teamA:bot,teamB:'cheesefetchbugnav'});
    if(!flag('h2h-only')) jobs.push({kind:`mirror-${p}`,map,teamA:bot,teamB:bot});
    if(flag('vs-hybrid')) jobs.push({kind:`h2h-${p}-hybrid`,map,teamA:bot,teamB:'cheesefetchhybrid'});
  }
}
function runProcess(cmd,argv){return new Promise((resolve,reject)=>{
 const child=spawn(cmd,argv,{stdio:['ignore','pipe','pipe']});let out='',err='';
 child.stdout.on('data',d=>{out+=d.toString()});child.stderr.on('data',d=>{err+=d.toString()});
 child.on('error',reject);child.on('close',code=>resolve({code,out,err}));
});}
function parseStats(logText){
 const teams={A:{deliveries:0,cheeseDelivered:0,finalGlobalCheese:0,ratsBuilt:0,lastRound:0},
              B:{deliveries:0,cheeseDelivered:0,finalGlobalCheese:0,ratsBuilt:0,lastRound:0}};
 let exceptions=0;
 for(const line of logText.split(/\r?\n/)){
   if(/Exception|StackOverflowError|OutOfMemoryError|Bytecode limit exceeded/.test(line)) exceptions++;
   let m=line.match(/DELIVERY team=([AB]) planner=\w+ round=\d+ robot=\d+ amount=(\d+)/);
   if(m){teams[m[1]].deliveries++;teams[m[1]].cheeseDelivered+=Number(m[2]);continue;}
   m=line.match(/KING_STAT team=([AB]) planner=\w+ round=(\d+) global_cheese=(\d+) rats_built=(\d+)/);
   if(m){const t=teams[m[1]],rd=Number(m[2]);if(rd>=t.lastRound){t.lastRound=rd;t.finalGlobalCheese=Number(m[3]);t.ratsBuilt=Number(m[4]);}}
 }
 return {teams,exceptions};
}
function recordPath(job){return path.join(jobDir,`${job.kind}-${job.map}.json`)}
async function runJob(job){
 const mapHash=crypto.createHash('sha256').update(fs.readFileSync(`maps/${job.map}.map26`)).digest('hex');
 const runHash=crypto.createHash('sha256').update(codeHash+mapHash+job.kind+job.teamA+job.teamB).digest('hex');
 const dest=recordPath(job);
 if(flag('resume') && fs.existsSync(dest)){
   try {const cached=JSON.parse(fs.readFileSync(dest,'utf8'));if(cached.runHash===runHash) return cached;}catch{}
 }
 const replay=path.join(replayDir,`${job.kind}-${job.map}.bc26`);
 const r=await runProcess('java',[
 ...commonJvm,`-Dbc.game.team-a=${job.teamA}`,`-Dbc.game.team-b=${job.teamB}`,
 `-Dbc.game.team-a.package=${job.teamA}`,`-Dbc.game.team-b.package=${job.teamB}`,
 `-Dbc.game.maps=${job.map}`,`-Dbc.server.save-file=${replay}`,
 '-cp',cp,'battlecode.server.Main','-c=-'
 ]);
 const parsed=parseStats(r.out+'\n'+r.err);
 if(r.code!==0 || parsed.exceptions){
   const logPath=path.join(jobDir,`${job.kind}-${job.map}.log`);
   fs.writeFileSync(logPath,r.out+'\n'+r.err);
   const flagged=(r.out+'\n'+r.err).split(/\r?\n/)
      .filter(line=>/Exception|StackOverflowError|OutOfMemoryError|Bytecode limit exceeded/.test(line))
      .slice(0,8).join(' | ');
   throw new Error(`Failed ${job.kind}/${job.map}: engine exit=${r.code}, exceptions=${parsed.exceptions}; see ${logPath}; ${flagged}`);
 }
 if(!flag('keep-replays')){try{fs.unlinkSync(replay)}catch{}}
 const value={...job,runHash,...parsed};
 fs.writeFileSync(dest,JSON.stringify(value,null,2)+'\n');
 return value;
}
function pct(a,b){return b>0?(a/b-1)*100:null;}
function csvCell(v){return v==null?'':String(v).includes(',')?JSON.stringify(String(v)):v;}
async function main(){
 console.log(`Bubble swarm: ${jobs.length} jobs on ${maps.length} official maps. tag=${tag}, workers=${workers}`);
 let next=0,done=0;const results=new Array(jobs.length);
 async function worker(){while(true){const i=next++;if(i>=jobs.length)break;results[i]=await runJob(jobs[i]);done++;if(done%10===0||done===jobs.length)console.log(`Completed ${done}/${jobs.length}`);}}
 await Promise.all(Array.from({length:Math.min(jobs.length,workers)},()=>worker()));
 const perMap=[];
 for(const m of maps){
   const row={map:m.replace(/^Official_/, '')};
   for(const p of ['bubblelrta']){
     const r=results.find(r=>r.map===m&&r.kind===`h2h-${p}-bugnav`);
     row[`${p}_cheese`]=r.teams.A.cheeseDelivered;
     row[`${p}_bugnav_cheese`]=r.teams.B.cheeseDelivered;
     row[`${p}_h2h_pct`]=pct(r.teams.A.cheeseDelivered,r.teams.B.cheeseDelivered);
     row[`${p}_rats`]=r.teams.A.ratsBuilt;
     row[`${p}_bugnav_rats`]=r.teams.B.ratsBuilt;
     const mr=results.find(r=>r.map===m&&r.kind===`mirror-${p}`);
     if(mr){row[`${p}_mirror_cheese`]=mr.teams.A.cheeseDelivered+mr.teams.B.cheeseDelivered;row[`${p}_mirror_rats`]=mr.teams.A.ratsBuilt+mr.teams.B.ratsBuilt;}
   }
   perMap.push(row);
 }
 const summary={tag,engineVersion,codeHash,maps:maps.length,total_matches:results.length,per_map:perMap,
  includes_mirrors:!flag('h2h-only'),includes_vs_hybrid:flag('vs-hybrid')};
 fs.writeFileSync(path.join(outDir,'summary.json'),JSON.stringify(summary,null,2)+'\n');
 const fields=['map',...['bubblelrta'].flatMap(p=>[`${p}_cheese`,`${p}_bugnav_cheese`,`${p}_h2h_pct`,`${p}_rats`,`${p}_bugnav_rats`,`${p}_mirror_cheese`,`${p}_mirror_rats`])];
 fs.writeFileSync(path.join(outDir,'per-map.csv'),fields.join(',')+'\n'+perMap.map(r=>fields.map(k=>csvCell(r[k])).join(',')).join('\n')+'\n');
 for(const p of ['bubblelrta']){
   const rs=results.filter(r=>r.kind===`h2h-${p}-bugnav`);
   const a=rs.reduce((s,r)=>s+r.teams.A.cheeseDelivered,0),b=rs.reduce((s,r)=>s+r.teams.B.cheeseDelivered,0);
   const wins=rs.filter(r=>r.teams.A.cheeseDelivered>r.teams.B.cheeseDelivered).length;
   console.log(`${p}: ${wins}/${rs.length} H2H wins vs BugNav, candidate cheese=${a}, opponent=${b}, ratio=${pct(a,b)?.toFixed(2)}%`);
 }
 console.log(`Saved ${path.join(outDir,'summary.json')}`);
}
main().catch(e=>{console.error(e);process.exitCode=1});
