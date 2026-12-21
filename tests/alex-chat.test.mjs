import test from 'node:test';
import assert from 'node:assert/strict';
let handle, status='ok', lastFinish, upstreamCalls=0, context, maxTokens;
const uid='12345678-1234-1234-1234-123456789abc';
globalThis.Deno={env:{get:k=>({SUPABASE_URL:'https://test.supabase.co',SUPABASE_SERVICE_ROLE_KEY:'server',SUPABASE_ANON_KEY:'public',GROQ_API_KEY:'groq'})[k]},serve:f=>handle=f};
globalThis.fetch=async (input,opts={})=>{
  const u=String(input);
  if(u.endsWith('/auth/v1/user'))return opts.headers.Authorization==='Bearer valid'?Response.json({id:uid,role:'authenticated'}):Response.json({}, {status:401});
  if(u.endsWith('/models'))return Response.json({data:[{id:'llama-3.1-8b-instant',active:true},{id:'arbitrary'}]});
  if(u.endsWith('/rpc/alex_chat_reserve'))return Response.json(status);
  if(u.endsWith('/rpc/alex_chat_finish')){lastFinish=JSON.parse(opts.body);return Response.json(true);}
  if(u.includes('alex_chat_memory'))return Response.json([]);
  if(u.includes('alex_chat_turns'))return Response.json([{prompt:'прошлый вопрос',answer:'прошлый ответ'}]);
  if(u.endsWith('/chat/completions')){
    upstreamCalls++;context=JSON.parse(opts.body).messages;maxTokens=JSON.parse(opts.body).max_completion_tokens;
    return new Response('data: {"choices":[{"delta":{"content":"Привет"}}]}\n\ndata: [DONE]\n\n');
  }
  throw Error(u);
};
await import('../supabase/functions/alex-chat/index.ts');
const call=(data,token='valid')=>handle(new Request('https://test/functions/v1/alex-chat',{method:'POST',headers:{Authorization:'Bearer '+token},body:JSON.stringify(data)}));
const chat={action:'chat',thread_id:uid,model:'llama-3.1-8b-instant',prompt:'Вопрос'};
test('invalid JWT denied',async()=>assert.equal((await call(chat,'fake')).status,401));
test('only active allowed models',async()=>assert.deepEqual(await (await call({action:'models'})).json(),{models:['llama-3.1-8b-instant']}));
test('arbitrary model rejected',async()=>assert.equal((await call({...chat,model:'arbitrary'})).status,400));
test('global rate limit prevents upstream request',async()=>{status='global_limit';assert.equal((await call(chat)).status,429);assert.equal(upstreamCalls,0);status='ok';});
test('SSE text, server context and persisted completion',async()=>{const r=await call(chat);assert.equal(r.status,200);assert.match(await r.text(),/Привет[\s\S]*"done":true/);assert.equal(lastFinish.p_answer,'Привет');assert.equal(lastFinish.p_user,uid);assert.equal(context[1].content,'прошлый вопрос');});

test("client output budget is clamped",async()=>{await (await call({...chat,max_tokens:256})).text();assert.equal(maxTokens,256);await (await call({...chat,max_tokens:900000})).text();assert.equal(maxTokens,4096);});
