// Offline DOM-contract smoke test: validates selections and scrubbing, not browser layout.
import fs from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';
const dir=process.argv[2]??'reports/hybrid-rerun-2026-11-21';
const html=fs.readFileSync(`${dir}/hybrid-routes.html`,'utf8');
const data=JSON.parse(html.match(/<script type="application\/json" id="hybrid-route-data">([\s\S]*?)<\/script>/)[1]);
const script=html.match(/<script>([\s\S]*?)<\/script>/)[1];
class Element {
  constructor(){this.children=[];this.attrs={};this.handlers={};this.value='';this.textContent='';this.clientWidth=736;}
  setAttribute(k,v){this.attrs[k]=v;}
  appendChild(e){this.children.push(e);return e;}
  replaceChildren(){this.children=[];}
  addEventListener(k,f){this.handlers[k]=f;}
  querySelector(id){assert(id.startsWith('#'));assert(elements[id.slice(1)],id);return elements[id.slice(1)];}
}
const elements=Object.fromEntries([...html.matchAll(/id="([^"]+)"/g)].map(m=>[m[1],new Element()]));
elements['hybrid-route-data'].textContent=JSON.stringify(data);
const context={document:{getElementById:id=>elements[id],createElement:()=>new Element(),createElementNS:()=>new Element()},
  window:{addEventListener(){}},ResizeObserver:class{constructor(f){this.f=f;}observe(){this.f();}},
  matchMedia:()=>({matches:false}),setInterval:()=>1,clearInterval(){}};
vm.runInNewContext(script,context);
let assignments=0;
for(const c of data.cases){
  elements['hybrid-scenario'].value=c.id;elements['hybrid-scenario'].handlers.change();
  assert.equal(elements['hybrid-episode'].children.length,c.episodes.length);
  for(let i=0;i<c.episodes.length;i++){
    const e=c.episodes[i];elements['hybrid-episode'].value=String(i);elements['hybrid-episode'].handlers.change();
    elements['hybrid-round'].value=String(e.finish);elements['hybrid-round'].handlers.input();
    assert(elements['hybrid-position'].textContent.includes(`(${e.path.at(-1).join(', ')})`));
    assert.equal(elements['hybrid-round-value'].textContent,`${e.finish} / ${e.finish}`);
    assert(!/NaN|undefined|Infinity/.test(JSON.stringify(elements['hybrid-map'])));
    if(e.classification!=='reachable')assert(elements['hybrid-outcome'].textContent.startsWith('Invalid goal'));
    assignments++;
  }
}
console.log(JSON.stringify({scenarios:data.cases.length,assignments,selectionAndScrubbing:'passed',browserLayout:'not tested by this harness'}));
