import assert from "node:assert/strict";
const uid="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const thread="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
let handler;
globalThis.Deno={env:{get:k=>({SUPABASE_URL:"https://stub.local",SUPABASE_SERVICE_ROLE_KEY:"test",SUPABASE_ANON_KEY:"test",GROQ_API_KEY:"test",TAVILY_API_KEY:"test"})[k]},serve:f=>{handler=f}};
const requests=new Map(),turns=new Map();
let modelCalls=[],prompts=[],searchCalls=0,forecastCalls=0,failModels=new Set(),memory="__ALEX_MEMORY_DISABLED__";
const json=(body,status=200)=>Response.json(body,{status});
globalThis.fetch=async (u,opts={})=>{
  const url=new URL(u), path=url.pathname;
  if(path==="/auth/v1/user")return json({id:uid,role:"authenticated"});
  if(path.endsWith("/models"))return json({data:[{id:"openai/gpt-oss-20b"},{id:"openai/gpt-oss-120b"}]});
  if(path.endsWith("/chat/completions")){
    const b=JSON.parse(opts.body); modelCalls.push(b.model);prompts.push(b.messages[0].content);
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
  if(path.endsWith("/alex_chat_memory")){
    if(opts.method==="POST"){memory=JSON.parse(opts.body).memory;return new Response(null,{status:204});}
    return json([{memory}]);
  }
  if(url.hostname==="api.tavily.com"){
    searchCalls++;return json({results:[{title:"Тестовая новость Кирова",url:"https://example.test/2026/12/1234.html",published_date:new Date().toISOString()}]});
  }
  if(url.hostname==="geocoding-api.open-meteo.com")return json({results:[{name:"Киров",admin1:"Кировская область",country:"Россия",latitude:58.6,longitude:49.6}]});
  if(url.hostname==="api.open-meteo.com"){forecastCalls++;return json({current:{temperature_2m:-5},current_units:{temperature_2m:"°C"}});}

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
failModels.clear();
memory="";
[status,answer]=await call({...payload,request_id:crypto.randomUUID(),prompt:"Запомни: тестовый факт"});assert.equal(status,200);assert.equal(memory,"тестовый факт");
const weatherId=crypto.randomUUID();
[status,answer]=await call({...payload,request_id:weatherId,prompt:"Погода в Кирове"});assert.equal(status,200);assert.equal(forecastCalls,1);assert.match(prompts.at(-1),/open-meteo/);
const newsId=crypto.randomUUID();
[status,answer]=await call({...payload,request_id:newsId,prompt:"1 новость Кирова сегодня"});assert.equal(status,200);assert.match(answer.answer,/Тестовая новость Кирова/);
const before=searchCalls;
[status,answer]=await call({...payload,request_id:newsId,prompt:"1 новость Кирова сегодня"});assert.equal(status,200);assert.equal(searchCalls,before);
const {request_id,...legacy}=payload;
[status,answer]=await call(legacy);assert.equal(status,200);
console.log("PASS: fallback, replay, status, conflict, failed request, memory, weather, news, legacy client");
