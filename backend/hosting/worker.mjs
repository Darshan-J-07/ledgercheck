export function createDemoHandler(data,assets={}) {
  const headers={'X-Content-Type-Options':'nosniff','Referrer-Policy':'strict-origin-when-cross-origin','Cache-Control':'public, max-age=60'};
  const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers:{...headers,'Content-Type':'application/json; charset=utf-8'}});
  return async function fetch(request) {
    const url=new URL(request.url),method=request.method,path=url.pathname;
    if(!['GET','HEAD','OPTIONS'].includes(method)) return json({message:'This demo is read-only. Run LedgerCheck locally to import CSVs.',rowErrors:[]},403);
    if(method==='OPTIONS')return new Response(null,{status:204,headers:{Allow:'GET, HEAD, OPTIONS',...headers}});
    let response;
    if(path==='/api/v1/config')response=json({readOnly:true,mode:'immutable-snapshots',engine:data.engine});
    else if(path==='/api/v1/health')response=json({status:'UP',readOnly:true});
    else if(path==='/api/v1/reconciliations')response=json(data.history);
    else if(path.startsWith('/api/v1/reconciliations/')){
      const id=decodeURIComponent(path.slice('/api/v1/reconciliations/'.length));
      const run=id==='latest'?data.runs.at(-1):data.runs.find(r=>r.runId===id);
      response=run?json(run):json({message:'No reconciliation run found.',rowErrors:[]},404);
    } else if(path.startsWith('/api/'))response=json({message:'Route not found.',rowErrors:[]},404);
    else {
      const asset=assets[path==='/'?'/index.html':path];
      response=asset?new Response(Uint8Array.from(atob(asset.body),c=>c.charCodeAt(0)),{headers:{...headers,'Content-Type':asset.type}}):json({message:'Page not found.',rowErrors:[]},404);
    }
    return method==='HEAD'?new Response(null,{status:response.status,headers:response.headers}):response;
  };
}
