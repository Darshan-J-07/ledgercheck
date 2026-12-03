import { test, expect } from '@playwright/test';
import { readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import pg from 'pg';
const fixtures=path.resolve('../backend/fixtures');
// This dedicated schema is used only by the browser-test backend on port 8081.
test.beforeAll(async()=>{
  const db=new pg.Client({connectionString:process.env.E2E_DATABASE_URL || 'postgresql://ledgercheck:ledgercheck_local@127.0.0.1:54329/ledgercheck'});
  await db.connect();
  try{await db.query('TRUNCATE ledgercheck_browser.import_rows,ledgercheck_browser.source_records,ledgercheck_browser.imports,ledgercheck_browser.reconciliation_runs RESTART IDENTITY CASCADE');}finally{await db.end();}
});
test('real PostgreSQL import, source review, replays, rollback, late payout and history',async({page})=>{
  const browserErrors:string[]=[];page.on('pageerror',e=>browserErrors.push(e.message));
  await page.goto('/');await expect(page.getByText('Your first reconciliation is one import away.')).toBeVisible();
  async function importFile(kind:string,name:string){
    await page.getByRole('button',{name:'Import CSV',exact:true}).click();
    const dialog=page.getByRole('dialog');await dialog.getByLabel('Record type').selectOption(kind);
    await dialog.getByLabel('Reconcile as of').fill('2026-12-04');
    await dialog.getByLabel('Choose CSV file').setInputFiles(path.join(fixtures,name+'.csv'));
    const response=page.waitForResponse(r=>r.url().includes('/imports/')&&r.request().method()==='POST');
    await dialog.getByRole('button',{name:'Import CSV',exact:true}).click();
    const r=await response;const body=await r.json();
    await expect(r.ok()?dialog.locator('.receipt'):dialog.getByRole('alert')).toBeVisible(); await expect(dialog.getByRole('button',{name:'Close',exact:true})).toBeEnabled();
    return {r,body,dialog};
  }
  for(const kind of ['orders','refunds','payouts']){const {body,dialog}=await importFile(kind,kind);expect(body.status).toBe('IMPORTED');await expect(dialog.getByText('Import complete',{exact:true})).toBeVisible();await dialog.getByRole('button',{name:'Close',exact:true}).click();}
  await expect(page.getByTestId('matched-count')).toHaveText('1');await expect(page.getByTestId('affected-count')).toHaveText('2');await expect(page.getByTestId('pending-count')).toHaveText('0');
  await expect(page.getByTestId('expected-total')).toHaveText('₹2,202.00');await expect(page.getByTestId('reported-total')).toHaveText('₹1,662.00');
  await expect(page.getByRole('button',{name:/Inspect .* for ORD/})).toHaveCount(3);
  const baseline=await (await page.request.get('/api/v1/reconciliations/latest')).json(); await writeFile('../evidence/baseline-result.json',JSON.stringify(baseline,null,2));
  await page.screenshot({path:'../evidence/dashboard-before-late.png',fullPage:true});
  await page.getByRole('button',{name:'Inspect Missing payout for ORD-002'}).click();
  let dialog=page.getByRole('dialog');await expect(dialog.getByText('₹590.00',{exact:true})).toBeVisible();await expect(dialog.getByText('orders.csv · row 3')).toBeVisible();await expect(dialog.getByText('2026-12-04',{exact:true})).toBeVisible();
  await page.screenshot({path:'../evidence/missing-payout-source.png',fullPage:true});await page.keyboard.press('Escape');await expect(dialog).not.toBeVisible();
  await expect(page.getByRole('button',{name:'Inspect Missing payout for ORD-002'})).toBeFocused();
  await page.getByRole('button',{name:'Inspect Refund mismatch for ORD-003'}).click();dialog=page.getByRole('dialog');
  await expect(dialog.getByText('₹150.00',{exact:true})).toBeVisible();await expect(dialog.getByText('₹100.00',{exact:true})).toBeVisible();
  for(const ref of ['orders.csv · row 4','refunds.csv · row 3','payouts.csv · row 3'])await expect(dialog.getByText(ref)).toBeVisible();
  await page.screenshot({path:'../evidence/refund-source-trace.png',fullPage:true});await dialog.getByRole('button',{name:'Done'}).click();
  await page.getByRole('button',{name:'Inspect Net mismatch for ORD-003'}).click();dialog=page.getByRole('dialog');await expect(dialog.getByText('₹732.00',{exact:true})).toBeVisible();await expect(dialog.getByText('₹782.00',{exact:true})).toBeVisible();await dialog.getByRole('button',{name:'Done'}).click();
  const replay=await importFile('payouts','payouts');expect(replay.body.status).toBe('REPLAYED');expect(replay.body.insertedRows).toBe(0);await expect(replay.dialog.getByText('File already imported')).toBeVisible();await replay.dialog.getByRole('button',{name:'Close',exact:true}).click();
  const other=await importFile('payouts','payouts-same-records');expect(other.body.insertedRows).toBe(0);expect(other.body.skippedRows).toBe(2);await other.dialog.getByRole('button',{name:'Close',exact:true}).click();
  await expect(page.getByTestId('reported-total')).toHaveText('₹1,662.00');
  const bytes=await readFile(path.join(fixtures,'payouts.csv'));
  const simultaneous=await Promise.all(Array.from({length:4},()=>page.request.post('/api/v1/imports/payouts',{multipart:{file:{name:'payouts.csv',mimeType:'text/csv',buffer:bytes},asOf:'2026-12-04'}})));
  for(const response of simultaneous){expect(response.ok()).toBeTruthy();expect((await response.json()).insertedRows).toBe(0);}
  const conflict=await importFile('payouts','payouts-conflict');expect(conflict.r.status()).toBe(400);expect(conflict.body.rowErrors[0]).toMatchObject({row:3,field:'payout_id'});await expect(conflict.dialog.getByText('Row 3 · payout_id')).toBeVisible();await page.screenshot({path:'../evidence/atomic-conflict-error.png',fullPage:true});await conflict.dialog.getByRole('button',{name:'Close',exact:true}).click();
  const unchanged=await (await page.request.get('/api/v1/reconciliations/latest')).json();expect(unchanged.summary.reportedNetMinor).toBe(166200);
  const late=await importFile('payouts','payouts-late');expect(late.body.insertedRows).toBe(1);await late.dialog.getByRole('button',{name:'Close',exact:true}).click();
  await expect(page.getByTestId('matched-count')).toHaveText('2');await expect(page.getByTestId('affected-count')).toHaveText('1');await expect(page.getByTestId('reported-total')).toHaveText('₹2,252.00');await expect(page.getByRole('button',{name:'Inspect Missing payout for ORD-002'})).toHaveCount(0);
  await writeFile('../evidence/after-late-result.json',JSON.stringify(await (await page.request.get('/api/v1/reconciliations/latest')).json(),null,2)); await page.screenshot({path:'../evidence/dashboard-after-late.png',fullPage:true}); const old=await (await page.request.get('/api/v1/reconciliations/'+baseline.runId)).json();expect(old).toEqual(baseline);
  await page.getByLabel('Reconciliation run').selectOption(baseline.runId);await expect(page.getByText('You’re viewing an immutable earlier run.')).toBeVisible();await expect(page.getByRole('button',{name:'Inspect Missing payout for ORD-002'})).toBeVisible();
  await page.getByRole('button',{name:'Return to latest'}).click();await expect(page.getByTestId('matched-count')).toHaveText('2');
  await page.getByLabel('Search by order ID').fill('ORD-003');await page.getByLabel('Filter finding type').selectOption('NET_MISMATCH');await expect(page.getByRole('button',{name:/Inspect .* for ORD/})).toHaveCount(1);
  await page.getByLabel('Search by order ID').fill('NO-SUCH-ORDER');await expect(page.getByText('No findings match your filters.')).toBeVisible();await page.getByRole('button',{name:'Clear filters'}).click();
  await page.setViewportSize({width:390,height:844});await page.screenshot({path:'../evidence/mobile.png',fullPage:true});expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBeTruthy();
  await page.getByRole('button',{name:'Inspect Refund mismatch for ORD-003'}).click();await expect(page.getByRole('dialog')).toBeVisible();await page.keyboard.press('Escape');
  expect(browserErrors).toEqual([]);
});


