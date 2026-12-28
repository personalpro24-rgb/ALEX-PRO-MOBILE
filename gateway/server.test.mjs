import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createGateway } from './server.mjs';

const key = 'sb_publishable_test';
const id = '11111111-2222-4333-8444-555555555555';
test('allowlisted relay: JSON, credentials, IDs, non-proxy, no cache', async t => {
  const calls = [];
  const server = createGateway(async (url, opts) => {
    calls.push({url, opts});
    return Response.json({answer:'ok',done:true});
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => server.close());
  const base = 'http://127.0.0.1:' + server.address().port;
  const headers = {apikey:key,authorization:'Bearer test.jwt.value','content-type':'application/json'};
  assert.equal((await fetch(base+'/health')).status,200);
  assert.equal((await fetch(base+'/rest/v1/alex_chat_turns',{headers})).status,404);
  assert.equal((await fetch(base+'/functions/v1/alex-chat',{method:'POST',headers:{...headers,authorization:''},body:'{}'})).status,401);
  assert.equal((await fetch(base+'/functions/v1/alex-chat',{method:'POST',headers,body:'{"action":"chat"}'})).status,400);
  const response = await fetch(base+'/functions/v1/alex-chat',{method:'POST',headers,body:JSON.stringify({action:'chat',request_id:id,thread_id:id,response_format:'sse',prompt:'hello'})});
  assert.equal(response.status,200);
  assert.equal(response.headers.get('cache-control'),'no-store, private');
  assert.equal((await response.json()).answer,'ok');
  assert.equal(calls.length,1);
  assert.equal(calls[0].url.hostname,'xomrrnbupctoqsnyport.supabase.co');
  assert.equal(calls[0].opts.redirect,'error');
  assert.equal(calls[0].opts.headers.authorization,headers.authorization);
  assert.equal(JSON.parse(calls[0].opts.body).request_id,id);
  assert.equal(JSON.parse(calls[0].opts.body).response_format,'json');
  assert.equal((await fetch(base+'/rest/v1/rpc/alex_chat_recover?p_request='+id+'&p_thread='+id,{headers})).status,200);
  assert.equal((await fetch(base+'/auth/v1/token?grant_type=refresh_token',{method:'POST',headers,body:'{"refresh_token":"test"}'})).status,200);
  assert.equal(calls[2].opts.headers.authorization,undefined);
});
