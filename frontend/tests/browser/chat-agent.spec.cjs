const { test, expect } = require('@playwright/test');
async function install(page) {
  const state = { calls: [], conversations: [], fail: false, wait: null, release: null };
  await page.route('**/api/**', async route => {
    const req=route.request();const path=new URL(req.url()).pathname;const body=req.postDataJSON();state.calls.push({path,method:req.method(),body});
    const send=(data,status=200)=>route.fulfill({status,contentType:'application/json',body:JSON.stringify(data)});
    if(path==='/api/auth/session')return send({username:'admin',role:'ADMIN'});
    if(path==='/api/auth/csrf')return send({headerName:'X-CSRF-TOKEN',token:'test'});
    if(path==='/api/admin/fulfillment/orders')return send([]);
    if(path==='/api/admin/agent/sql/status')return send({enabled:false,ready:false});
    if(path==='/api/admin/agent/conversations') {
      if(req.method()==='GET')return send(state.conversations);
      const c={id:state.conversations.length+1,createdAt:'2026-12-12T04:00:00Z',confirmed:{},turns:[]};state.conversations.push(c);return send(c);
    }
    const match=/^\/api\/admin\/agent\/conversations\/(\d+)(?:\/turns(?:\/(\d+)\/retry)?)?$/.exec(path);
    if(match) {
      const c=state.conversations.find(c=>c.id===Number(match[1]));if(req.method()==='GET')return send(c);
      if(state.fail){state.fail=false;return send({detail:'请求暂不可用'},503);}
      let pref=body?.returnSql===undefined ? {returnSql:true,returnQueryResult:!(body?.question ?? '').includes('生成SQL'),source:'DEFAULT'} : {...body,source:'UI'};
      if(match[2])pref=c.turns.find(t=>t.id===Number(match[2])).outputPreference;
      const result={columns:[{name:'value',type:'DECIMAL',unit:'CNY'}],rows:[[318]],truncated:false,executedAt:'2026-12-12T04:00:01Z',durationMs:1};
      const turn={id:c.turns.length+1,question:body?.question||'重试',releaseVersion:'V1',schemaVersion:'S1',createdAt:'2026-12-12T04:00:00Z',
        status:pref.returnQueryResult?'QUERY':'SQL_GENERATED',executionStatus:pref.returnQueryResult?'EXECUTED':'NOT_EXECUTED',
        outputPreference:pref,message:pref.returnQueryResult?'查询成功':'SQL已生成并校验，未执行查询。',conditions:{},durationMs:1,evidence:[],pendingFields:[],path:[],
        ...(pref.returnSql ? {sql:'SELECT amount FROM q_order_events',sqlParameters:['PAYMENT']} : {}),sqlResult:pref.returnQueryResult?result:null};
      if(body?.question==='失败') {turn.status='RETRYABLE_FAILURE';turn.message='查询暂不可用，请重试。';turn.sqlResult=null;}
      if(state.wait){await state.wait;state.wait=null;}
      c.turns.push(turn);return send(turn);
    }
    return send({detail:path},500);
  });
  await page.goto('/admin/');await page.getByRole('button',{name:'经营问数',exact:true}).click();
  await expect(page.getByLabel('经营问题')).toBeEnabled();return state;
}
async function ask(page,text){await page.getByLabel('经营问题').fill(text);await page.getByRole('button',{name:'发送问题'}).click();await expect(page.getByLabel('经营问题')).toBeEnabled();}
const lastTurn=page=>page.locator('article.turn').last();
test('AUTO、单选和恢复默认保留每轮请求契约及旧历史',async({page})=>{
  const state=await install(page);
  await expect(page.getByRole('radio',{name:'仅生成 SQL'})).not.toBeChecked();await expect(page.getByRole('radio',{name:'仅返回查询结果'})).not.toBeChecked();
  await ask(page,'本周实付');expect(state.calls.filter(c=>c.path.endsWith('/turns')).at(-1).body).toEqual({question:'本周实付'});
  await expect(lastTurn(page).getByRole('table')).toContainText('318');await expect(lastTurn(page).locator('pre')).toContainText('SELECT');
  await page.getByRole('radio',{name:'仅生成 SQL'}).check();await ask(page,'本周实付');
  expect(state.calls.filter(c=>c.path.endsWith('/turns')).at(-1).body).toEqual({question:'本周实付',returnSql:true,returnQueryResult:false});
  await expect(lastTurn(page)).toContainText('未执行');await expect(lastTurn(page).getByRole('table')).toHaveCount(0);await expect(lastTurn(page)).toContainText('PAYMENT');
  await page.getByRole('radio',{name:'仅返回查询结果'}).check();await ask(page,'生成SQL');
  await expect(lastTurn(page).getByRole('table')).toContainText('318');await expect(lastTurn(page).locator('pre')).toHaveCount(0);
  expect(state.conversations[0].turns.at(-1)).not.toHaveProperty('sql');
  await page.getByLabel('历史会话').selectOption('1');await expect(lastTurn(page).locator('pre')).toHaveCount(0);
  await page.getByRole('button',{name:'恢复默认'}).click();await ask(page,'生成SQL');
  expect(state.calls.filter(c=>c.path.endsWith('/turns')).at(-1).body).toEqual({question:'生成SQL'});await expect(lastTurn(page)).toContainText('未执行');
});
test('在途选项冻结，重试不携带新选择，HTTP失败可恢复',async({page})=>{
  const state=await install(page);await page.getByRole('radio',{name:'仅生成 SQL'}).check();
  state.wait=new Promise(resolve=>state.release=resolve);
  await page.getByLabel('经营问题').fill('本周实付');await page.getByRole('button',{name:'发送问题'}).click();
  await expect.poll(()=>state.calls.filter(c=>c.path.endsWith('/turns')).length).toBe(1);
  await page.getByRole('radio',{name:'仅返回查询结果'}).check();state.release();await expect(page.getByLabel('经营问题')).toBeEnabled();
  expect(state.conversations[0].turns.at(-1).outputPreference.returnQueryResult).toBe(false);
  await ask(page,'失败');await page.getByRole('radio',{name:'仅生成 SQL'}).check();await page.getByRole('button',{name:'按原条件重试'}).click();
  await expect(lastTurn(page).getByRole('table')).toContainText('318');expect(state.calls.find(c=>c.path.endsWith('/retry')).body).toBeNull();
  state.fail=true;await ask(page,'再问');await expect(page.getByRole('alert')).toContainText('请求暂不可用');await ask(page,'再问');await expect(lastTurn(page)).toContainText('未执行');
});
