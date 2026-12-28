import assert from "node:assert/strict";
const uid="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const thread="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
let handler;
globalThis.Deno={env:{get:k=>({SUPABASE_URL:"https://stub.local",SUPABASE_SERVICE_ROLE_KEY:"test",SUPABASE_ANON_KEY:"test",GROQ_API_KEY:"test"})[k]},serve:f=>{handler=f}};
const requests=new Map(),turns=new Map();
let modelCalls=[],failModels=new Set(),memory="__ALEX_MEMORY_DISABLED__";
const json=(body,status=200)=>Response.json(body,{status});
globalThis.fetch=async (u,opts={})=>{
  const url=new URL(u), path=url.pathname;
  if(path==="/auth/v1/user")return json({id:uid,role:"authenticated"});
  if(path.endsWith("/models"))return json({data:[{id:"openai/gpt-oss-20b"},{id:"openai/gpt-oss-120b"}]});
  if(path.endsWith("/chat/completions")){
    const b=JSON.parse(opts.body); modelCalls.push(b.model);
    if(failModels.has(b.model)) return json({},503);
    return json({usage:{total_tokens:12},choices:[{finish_reason:"stop",message:{content:"Привет"}}]});
  }
  if(path.endsWith("/alex_chat_reserve")){
    const b=JSON.parse(opts.body);
    if(requests.has(b.p_id))return json({},409);
    requests.set(b.p_id,{status:"running",thread_id:b.p_thread});return json("ok");
  }
  if(path.endsWith("/alex_chat_finish_usage")){
    const b=JSON.parse(opts.body);
    requests.get(b.p_id).status=b.p_ok?"done":"failed";
    if(b.p_ok)turns.set(b.p_id,{answer:b.p_answer,prompt:b.p_prompt,model:b.p_model});
    return json(true);
  }
  if(path.endsWith("/alex_chat_requests")){
    const id=url.searchParams.get("id").slice(3);
    return json(requests.has(id)?[requests.get(id)]:[]);
  }
  if(path.endsWith("/alex_chat_turns")){
    const id=url.searchParams.get("request_id")?.slice(3);
    return json(id&&turns.has(id)?[turns.get(id)]:[]);
  }
  if(path.endsWith("/alex_chat_memory"))return json([{memory}]);
  throw Error("Unexpected call: "+path);
};
await import("../functions/alex-chat/index.ts");
const call=async body=>{
  const r=await handler(new Request("https://stub.local/function",{method:"POST",headers:{authorization:"Bearer test"},body:JSON.stringify(body)}));
  return [r.status,await r.json()];
};
const id=crypto.randomUUID();
const payload={action:"chat",thread_id:thread,request_id:id,prompt:"Привет",mode:"fast",max_tokens:64,response_format:"json"};
failModels.add("openai/gpt-oss-20b");
let [status,answer]=await call(payload);
assert.equal(status,200);assert.equal(answer.answer,"Привет");
assert.deepEqual(modelCalls,["openai/gpt-oss-20b","openai/gpt-oss-120b"]);
assert.equal(turns.size,1);
[status,answer]=await call(payload);
assert.equal(status,200);assert.equal(modelCalls.length,2);assert.equal(turns.size,1);
[status,answer]=await call({action:"request_status",request_id:id,thread_id:thread});
assert.equal(answer.state,"done");assert.equal(answer.answer,"Привет");
[status,answer]=await call({...payload,prompt:"Другой текст"});
assert.equal(status,409);
const pending=crypto.randomUUID();requests.set(pending,{status:"running"});
[status,answer]=await call({...payload,request_id:pending});assert.equal(status,409);
[status,answer]=await call({action:"memory_get"});assert.deepEqual(answer,{memory:"",enabled:false});
failModels.add("openai/gpt-oss-120b");
const bad=crypto.randomUUID();
[status,answer]=await call({...payload,request_id:bad});assert.equal(status,502);
[status,answer]=await call({action:"request_status",request_id:bad,thread_id:thread});assert.equal(answer.state,"failed");
assert.equal(turns.size,1);
console.log("PASS: model fallback, replay, status, conflict, memory, failed request");
