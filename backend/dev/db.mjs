import EmbeddedPostgres from 'embedded-postgres';
import {existsSync} from 'node:fs';
import {resolve} from 'node:path';
const databaseDir=resolve(import.meta.dirname,'.data');
const pg=new EmbeddedPostgres({databaseDir,port:54329,user:'ledgercheck',password:'ledgercheck_local',persistent:true,postgresFlags:['-h','127.0.0.1'],onLog:()=>{},onError:console.error});
try {
  if(!existsSync(resolve(databaseDir,'PG_VERSION'))) await pg.initialise();
  await pg.start();
  const client=pg.getPgClient();await client.connect();
  if(!(await client.query("select datname from pg_database where datname='ledgercheck'")).rows.length) await client.query('CREATE DATABASE ledgercheck');
  console.log((await client.query('select version()')).rows[0].version);await client.end();
  console.log('LedgerCheck PostgreSQL ready at 127.0.0.1:54329. Ctrl+C to stop.');
  let stopping=false;
  const stop=async()=>{if(stopping)return;stopping=true;await pg.stop();process.exit(0);};
  process.on('SIGINT',stop);process.on('SIGTERM',stop);
  setInterval(()=>{},30000);
} catch(error){console.error(error);try{await pg.stop();}catch{}process.exit(1);}
