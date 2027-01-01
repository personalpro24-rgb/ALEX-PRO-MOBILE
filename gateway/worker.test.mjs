import { test } from 'node:test';
import assert from 'node:assert/strict';
import worker from './worker.mjs';
const key = 'sb_publishable_ghZfc_5KbYXRwUaH6-VdUg_XVEzgAyI';
const id = '11111111-2222-4333-8444-555555555555';
const headers = {apikey:key,authorization:'Bearer test.jwt.signature','content-type':'application/json'};
const calls=[];

const send=(path,method='GET',body,custom=headers)=>worker.fetch(new Request('https://gateway.invalid'+path,{method,headers:custom,body:body===undefined?undefined:JSON.stringify(body)}));
test('fixed routes, auth, request ID, JSON, no redirects or caching',async t=>{
  t.mock.method(globalThis,'fetch',async (url, opts)=>{calls.push({url,opts});return Response.json({answer:'ok',done:true});});
  assert.equal((await send('/health')).status,200);
  assert.equal((await send('/rest/v1/alex_chat_turns')).status,403);
  assert.equal((await send('/auth/v1/token?grant_type=password','POST',{})).status,403);
  assert.equal((await send('/auth/v1/signup','POST',{email:'test@example.invalid'})).status,400);
  assert.equal((await send('/functions/v1/alex-chat','POST',{}, {apikey:key})).status,401);
  assert.equal((await send('/functions/v1/alex-chat','POST',{action:'chat'},headers)).status,400);
  assert.equal((await send('/functions/v1/alex-chat','POST',{action:'chat',request_id:id,thread_id:id},{...headers,apikey:'wrong'})).status,401);
  const r=await send('/functions/v1/alex-chat','POST',{action:'chat',request_id:id,thread_id:id,response_format:'sse'});
  assert.equal(r.status,200);assert.equal(r.headers.get('cache-control'),'no-store, private');
  assert.equal((await r.json()).answer,'ok');
  assert.equal(calls.length,1);assert.equal(calls[0].opts.redirect,'error');
  assert.equal(calls[0].opts.headers.Authorization,headers.authorization);
  assert.equal(JSON.parse(calls[0].opts.body).request_id,id);
  assert.equal(JSON.parse(calls[0].opts.body).response_format,'json');
  assert.equal((await send('/rest/v1/rpc/alex_chat_recover?p_request='+id+'&p_thread='+id)).status,200);
  assert.equal((await send('/rest/v1/rpc/alex_chat_recover?p_request='+id+'&p_request='+id)).status,403);
  assert.equal((await send('/auth/v1/token?grant_type=refresh_token','POST',{refresh_token:'test'})).status,200);
  assert.equal(calls[2].opts.headers.Authorization,undefined);
  assert.equal((await send('/functions/v1/alex-chat','POST',{data:'x'.repeat(140000)})).status,413);
});
test('bad upstream body never exposed as a successful reply',async t=>{
  t.mock.method(globalThis,'fetch',async()=>new Response('garbage',{headers:{'content-type':'application/json'}}));
  const r=await worker.fetch(new Request('https://gateway.invalid/functions/v1/alex-chat',{method:'POST',headers,body:'{"action":"memory_get"}'}));
  assert.equal(r.status,502);
});
