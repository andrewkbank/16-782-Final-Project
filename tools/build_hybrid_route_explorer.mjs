import fs from 'node:fs';
import assert from 'node:assert/strict';
const dir=process.argv[2]??'reports/hybrid-rerun-2026-11-21';
const html=fs.readFileSync('tools/hybrid_routes_template.html','utf8').replace('__ROUTE_DATA__',
  fs.readFileSync(`${dir}/routes.json`,'utf8').trim().replaceAll('<','\\u003c'));
assert(Buffer.byteLength(html)<1024*1024,'Inline viewer exceeds 1 MiB');
fs.writeFileSync(`${dir}/hybrid-routes.html`,html);
console.log(`Wrote ${dir}/hybrid-routes.html (${Buffer.byteLength(html)} bytes)`);
