import {readFile,writeFile,mkdir,readdir} from 'node:fs/promises';
import {resolve,relative,extname} from 'node:path';
const root=resolve(import.meta.dirname,'../..');
const data=JSON.parse(await readFile(resolve(import.meta.dirname,'snapshots.json'),'utf8'));
const assets={};const dir=resolve(root,'frontend/dist');
const types={'.html':'text/html; charset=utf-8','.js':'text/javascript; charset=utf-8','.css':'text/css; charset=utf-8','.svg':'image/svg+xml','.csv':'text/csv; charset=utf-8'};
async function walk(folder){for(const entry of await readdir(folder,{withFileTypes:true})){const file=resolve(folder,entry.name);if(entry.isDirectory())await walk(file);else assets['/'+relative(dir,file).replaceAll('\\','/')]={body:(await readFile(file)).toString('base64'),type:types[extname(file)]||'application/octet-stream'};}}
await walk(dir);
const worker=await readFile(resolve(import.meta.dirname,'worker.mjs'),'utf8');
await mkdir(resolve(root,'dist/server'),{recursive:true});
await writeFile(resolve(root,'dist/server/index.js'),worker+'\nexport default {fetch:createDemoHandler('+JSON.stringify(data)+','+JSON.stringify(assets)+')};\n');
console.log('Built read-only Worker with '+Object.keys(assets).length+' frontend assets and two seeded snapshots.');
