import {createServer} from 'node:http';
import {readFile} from 'node:fs/promises';
const source=await readFile(new URL('../../dist/server/index.js',import.meta.url),'utf8');
const worker=(await import('data:text/javascript;base64,'+Buffer.from(source).toString('base64'))).default;
createServer(async(req,res)=>{
  try {
    const body=['GET','HEAD'].includes(req.method)?undefined:await new Promise(resolve=>{const chunks=[];req.on('data',c=>chunks.push(c));req.on('end',()=>resolve(Buffer.concat(chunks)));});
    const response=await worker.fetch(new Request('http://127.0.0.1:4173'+req.url,{method:req.method,headers:req.headers,body}));
    res.writeHead(response.status,Object.fromEntries(response.headers));res.end(Buffer.from(await response.arrayBuffer()));
  }catch(error){res.writeHead(500);res.end(String(error));}
}).listen(4173,'127.0.0.1',()=>console.log('Read-only deployment preview: http://127.0.0.1:4173'));
