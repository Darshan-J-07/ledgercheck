import type { Reconciliation, ImportResult, Kind, RowError, RunInfo } from './types';
import {sampleResponse} from './sampleResponse';
const base=(import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/,'');
export const mock=import.meta.env.VITE_MOCK_API === 'true';
export class ApiError extends Error {
  constructor(message:string,public rowErrors:RowError[]=[],public status=0) {super(message);}
}
async function request<T>(path:string,init?:RequestInit):Promise<T> {
  let response:Response;
  try { response=await fetch(`${base}/api/v1${path}`,init); }
  catch { throw new ApiError('Cannot reach the API. Check that the backend is running, then retry.'); }
  if (!response.ok) {
    const body=await response.json().catch(()=>({message:`Request failed (${response.status}).`}));
    throw new ApiError(body.message || `Request failed (${response.status}).`,body.rowErrors || [],response.status);
  }
  return response.json();
}
export async function getRun(id='latest'):Promise<Reconciliation|null> {
  if(mock) return sampleResponse;
  try { return await request<Reconciliation>(`/reconciliations/${encodeURIComponent(id)}`); }
  catch(error) { if(error instanceof ApiError && error.status===404 && id==='latest') return null; throw error; }
}
export async function getHistory():Promise<RunInfo[]> {return mock ? [{runId:'demo-run',asOf:'2026-12-04',createdAt:'2026-12-04T00:00:00Z'}] : request('/reconciliations');}
export async function getConfig():Promise<{readOnly:boolean}> {return mock?{readOnly:true}:request('/config');}
export async function upload(kind:Kind,file:File,asOf:string):Promise<ImportResult> {
  if(mock) throw new ApiError('Switch off VITE_MOCK_API to import into PostgreSQL.');
  const body=new FormData();body.set('file',file);body.set('asOf',asOf);
  return request(`/imports/${kind}`,{method:'POST',body});
}
