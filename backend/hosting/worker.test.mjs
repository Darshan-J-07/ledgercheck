import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDemoHandler} from './worker.mjs';
const data=JSON.parse(await readFile(new URL('snapshots.json',import.meta.url),'utf8'));
const handle=createDemoHandler(data);
test('hosted API rejects all writes regardless of body or path',async()=>{
  const before=JSON.stringify(data);
  for(const method of ['POST','PUT','PATCH','DELETE'])for(const type of ['text/plain','multipart/form-data; boundary=test','application/json']) {
    const response=await handle(new Request('https://demo.test/api/v1/imports/refunds',{method,headers:{'Content-Type':type},body:'not valid multipart'}));
    assert.equal(response.status,403);assert.match((await response.json()).message,/read-only/);
  }
  assert.equal(JSON.stringify(data),before);
});
test('both real-engine snapshots and their source rows remain available',async()=>{
  assert.equal((await (await handle(new Request('https://demo.test/api/v1/config'))).json()).readOnly,true);
  const history=await (await handle(new Request('https://demo.test/api/v1/reconciliations'))).json();assert.equal(history.length,2);
  for(const run of data.runs){const got=await (await handle(new Request('https://demo.test/api/v1/reconciliations/'+run.runId))).json();assert.deepEqual(got,run);assert.ok(got.findings.every(f=>f.sources.every(s=>s.fileName&&s.row>=2)));}
  assert.equal((await handle(new Request('https://demo.test/api/v1/reconciliations/unknown'))).status,404);
});
