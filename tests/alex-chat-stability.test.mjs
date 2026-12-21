import test from 'node:test';
import assert from 'node:assert/strict';
let deletedPath, deleteFails=false;
let handle, status='ok', lastFinish, upstreamCalls=0, context, maxTokens, scenario='ok', save=true, calls=[];
const uid='12345678-1234-1234-1234-123456789abc';
globalThis.Deno={env:{get:k=>({SUPABASE_URL:'https://test.supabase.co',SUPABASE_SERVICE_ROLE_KEY:'server',SUPABASE_ANON_KEY:'public',GROQ_API_KEY:'groq'})[k]},serve:f=>handle=f};
globalThis.fetch=async (input,opts={})=>{
  const u=String(input);
  if(u.endsWith('/auth/v1/user'))return opts.headers.Authorization==='Bearer valid'?Response.json({id:uid,role:'authenticated'}):Response.json({}, {status:401});
  if(u.endsWith('/models'))return Response.json({data:[{id:'llama-3.1-8b-instant',active:true},{id:'llama-3.3-70b-versatile',active:true}]});
  if(u.endsWith('/rpc/alex_chat_reserve'))return Response.json(status);
  if(u.endsWith('/rpc/alex_chat_finish')){lastFinish=JSON.parse(opts.body);return Response.json(save);}
  if(u.includes('alex_chat_memory'))return Response.json([]);
  if(u.includes('alex_chat_turns')&&opts.method==='DELETE'){deletedPath=u;return new Response(null,{status:deleteFails?503:204});}
  if(u.includes('alex_chat_turns'))return Response.json([{prompt:'прошлый вопрос',answer:'прошлый ответ'}]);
  if(u.endsWith('/chat/completions')){
    upstreamCalls++; const p=JSON.parse(opts.body); calls.push(p.model); context=p.messages;maxTokens=p.max_completion_tokens;assert.equal(p.stream,false);
    if(scenario==='fallback'&&p.model==='llama-3.3-70b-versatile')return Response.json({}, {status:429});
    if(scenario==='upstream502'&&p.model==='llama-3.3-70b-versatile')return Response.json({}, {status:502});
    if(scenario==='network')throw Error('network');
    return Response.json({choices:[{message:{content:scenario==='empty'?'':'Привет! Полный ответ.'},finish_reason:'stop'}]});
  }
  throw Error(u);
};
await import('../supabase/functions/alex-chat/index.ts');
const call=(data,token='valid')=>handle(new Request('https://test/functions/v1/alex-chat',{method:'POST',headers:{Authorization:'Bearer '+token},body:JSON.stringify(data)}));
const chat={action:'chat',thread_id:uid,mode:'auto',prompt:'Вопрос'};
test('invalid JWT denied',async()=>assert.equal((await call(chat,'fake')).status,401));
test('limit prevents provider use',async()=>{status='global_limit';assert.equal((await call(chat)).status,429);assert.equal(upstreamCalls,0);status='ok';});
test('finite SSE includes full answer, persisted before done',async()=>{const r=await call(chat);assert.equal(r.status,200);assert.equal(lastFinish.p_answer,'Привет! Полный ответ.');assert.equal(lastFinish.p_user,uid);assert.equal(context[1].content,'прошлый вопрос');assert.deepEqual((await r.text()).trim().split('\n\n').map(l=>JSON.parse(l.slice(6))),[{delta:'Привет! Полный ответ.'},{done:true}]);});
test('fallback on explicit rate rejection preserves actual model',async()=>{scenario='fallback';calls=[];assert.equal((await call({...chat,mode:'smart'})).status,200);assert.deepEqual(calls,['llama-3.3-70b-versatile','llama-3.1-8b-instant']);assert.equal(lastFinish.p_model,'llama-3.1-8b-instant');assert.match(context[0].content,/Текущий идентификатор: llama-3.1-8b-instant/);scenario='ok';});
test('empty answer never becomes success',async()=>{scenario='empty';assert.equal((await call(chat)).status,502);assert.equal(lastFinish.p_ok,false);scenario='ok';});
test('network failure releases lease without exposing partial response',async()=>{scenario='network';assert.equal((await call(chat)).status,502);assert.equal(lastFinish.p_ok,false);scenario='ok';});
test('DB failure never emits completion',async()=>{save=false;const r=await call(chat);assert.equal(r.status,503);assert.doesNotMatch(await r.text(),/"done":true/);save=true;});
test('token budget clamped',async()=>{await call({...chat,max_tokens:900000});assert.equal(maxTokens,4096);});


test('JSON negotiation returns saved completion',async()=>{
  const r=await call({...chat,response_format:'json'});assert.equal(r.status,200);assert.equal((await r.json()).answer,lastFinish.p_answer);assert.equal(lastFinish.p_ok,true);
});
test('deletion scoped to authenticated user, single and all',async()=>{
  assert.equal((await call({action:'delete',thread_id:'invalid'})).status,400);
  const r=await call({action:'delete',thread_id:uid});assert.equal(r.status,200);assert.equal((await r.json()).ok,true);assert.match(deletedPath,new RegExp('user_id=eq.'+uid+'&thread_id=eq.'+uid));
  assert.equal((await call({action:'delete'})).status,200);assert.ok(deletedPath.endsWith('user_id=eq.'+uid));
  deleteFails=true;assert.equal((await call({action:'delete'})).status,503);deleteFails=false;
});
test('models advertises protocol, no chat quota spent',async()=>{
  const prev=upstreamCalls; const r=await call({action:'models'});assert.equal(r.status,200);assert.equal((await r.json()).protocol,2);assert.equal(upstreamCalls,prev);
});

test('explicit upstream 502 switches to backup model',async()=>{
  scenario='upstream502';calls=[];const r=await call({...chat,mode:'smart',response_format:'json'});assert.equal(r.status,200);assert.deepEqual(calls,['llama-3.3-70b-versatile','llama-3.1-8b-instant']);assert.equal(lastFinish.p_model,'llama-3.1-8b-instant');scenario='ok';
});
