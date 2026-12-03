import {test,expect} from '@playwright/test';
test('unmatched refunds and payouts use correct amount labels and neutral expected values',async({page})=>{
  // Real imports into the disposable browser-test ledger; no mocked response.
  for(const [kind,body] of [
    ['refunds','refund_id,order_id,refund_minor\nREF-ORPHAN,ORPHAN-REFUND,15000\n'],
    ['payouts','payout_id,order_id,reported_refund_minor,net_minor\nPAY-ORPHAN,ORPHAN-PAYOUT,0,50000\n']
  ]){
    const response=await page.request.post('/api/v1/imports/'+kind,{multipart:{file:{name:kind+'-unmatched.csv',mimeType:'text/csv',buffer:Buffer.from(body)},asOf:'2026-12-04'}});
    expect(response.ok()).toBeTruthy();
  }
  await page.goto('/');
  const refund=page.getByRole('row').filter({hasText:'ORPHAN-REFUND'});
  await expect(refund.getByText('Refund amount',{exact:true})).toBeVisible();
  await expect(refund.getByText('—',{exact:true})).toBeVisible();
  await expect(refund.getByText('Net payout',{exact:true})).toHaveCount(0);
  await refund.getByRole('button',{name:'Inspect Unknown order for ORPHAN-REFUND'}).click();
  let dialog=page.getByRole('dialog');
  await expect(dialog.getByText('Refund amount',{exact:true})).toBeVisible();
  await expect(dialog.getByText('Expected amount',{exact:true})).toBeVisible();
  await expect(dialog.getByText('—',{exact:true})).toBeVisible();
  await expect(dialog.getByText('Reported net',{exact:true})).toHaveCount(0);
  await dialog.getByRole('button',{name:'Done'}).click();
  const payout=page.getByRole('row').filter({hasText:'ORPHAN-PAYOUT'});
  await expect(payout.getByText('Net payout',{exact:true})).toBeVisible();
  await payout.getByRole('button',{name:'Inspect Unknown order for ORPHAN-PAYOUT'}).click();
  dialog=page.getByRole('dialog');
  await expect(dialog.getByText('Reported net',{exact:true})).toBeVisible();
  await expect(dialog.getByText('—',{exact:true})).toBeVisible();
});
