import assert from "node:assert/strict";
const uid="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const thread="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
let handler; let modelCatalogCalls=0,modelCatalogUnavailable=false;
globalThis.Deno={env:{get:k=>({SUPABASE_URL:"https://stub.local",SUPABASE_SERVICE_ROLE_KEY:"test",SUPABASE_ANON_KEY:"test",GROQ_API_KEY:"test",TAVILY_API_KEY:"test"})[k]},serve:f=>{handler=f}};
const requests=new Map(),turns=new Map();
let modelCalls=[],prompts=[],searchCalls=0,forecastCalls=0,failModels=new Set(),memory="__ALEX_MEMORY_DISABLED__";
let geocoderCalls=0,geocoderMode="normal",forecastMode="normal",forecastCoordinates=[];
const cities=[
 {id:548408,name:"Киров",admin1:"Кировская область",country:"Россия",country_code:"RU",feature_code:"PPLA",latitude:58.6,longitude:49.6},
 {id:548410,name:"Киров",admin1:"Калужская область",country:"Россия",country_code:"RU",feature_code:"PPLA2",latitude:54.08,longitude:34.3},
 {id:1234,name:"Тужа",admin1:"Кировская область",country:"Россия",country_code:"RU",feature_code:"PPL",latitude:57.6,longitude:47.9},
 {id:9999,name:"Кировск",admin1:"Другой регион",country:"Россия",country_code:"RU",feature_code:"PPL",latitude:67.6,longitude:33.6}
];
const json=(body,status=200)=>Response.json(body,{status});
globalThis.fetch=async (u,opts={})=>{
  const url=new URL(u), path=url.pathname;
  if(path==="/auth/v1/user")return json({id:uid,role:"authenticated"});
  if(path.endsWith("/models")){modelCatalogCalls++;if(modelCatalogUnavailable)return json({},503);return json({data:[{id:"openai/gpt-oss-20b"},{id:"openai/gpt-oss-120b"}]});}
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
    if(b.p_ok)turns.set(b.p_id,{answer:b.p_answer,prompt:b.p_prompt,model:b.p_model,thread_id:requests.get(b.p_id).thread_id});
    return json(true);
  }
  if(path.endsWith("/alex_chat_requests")){
    const id=url.searchParams.get("id").slice(3);
    return json(requests.has(id)?[requests.get(id)]:[]);
  }
  if(path.endsWith("/alex_chat_turns")){
    const id=url.searchParams.get("request_id")?.slice(3);
    if(id)return json(turns.has(id)?[turns.get(id)]:[]); return json([...turns.values()].reverse().filter(t=>t.thread_id===url.searchParams.get("thread_id")?.slice(3)).slice(0,15));
  }
  if(path.endsWith("/alex_chat_memory")){
    if(opts.method==="POST"){memory=JSON.parse(opts.body).memory;return new Response(null,{status:204});}
    return json([{memory}]);
  }
  if(url.hostname==="api.tavily.com"){
    searchCalls++;return json({results:[{title:"Тестовая новость Кирова",url:"https://example.test/2026/12/1234.html",published_date:new Date().toISOString()}]});
  }
  if(url.hostname==="geocoding-api.open-meteo.com"){
    geocoderCalls++;
    if(geocoderMode==="error")return json({error:true},503);
    if(geocoderMode==="empty")return json({results:[]});
    const name=url.searchParams.get("name");
    // Open-Meteo may return a fuzzy match first; exact city selection must reject it.
    if(["Киров","Кирове"].includes(name))return json({results:[cities[3],cities[1],cities[0]]});
    if(name==="Тужа")return json({results:[cities[2]]});
    return json({results:[]});
  }
  if(url.hostname==="api.open-meteo.com"){
    forecastCalls++;forecastCoordinates.push([Number(url.searchParams.get("latitude")),Number(url.searchParams.get("longitude"))]);
    if(forecastMode==="error")return json({error:true},503);
    if(forecastMode==="empty")return json({current:{},current_units:{}});
    return json({
      current:{time:"2027-01-02T10:00",temperature_2m:-5,apparent_temperature:-8,relative_humidity_2m:80,weather_code:71,wind_speed_10m:6},
      current_units:{temperature_2m:"°C",wind_speed_10m:"km/h"},
      daily:{time:["2027-01-02","2027-01-03"],temperature_2m_min:[-10,-9],temperature_2m_max:[-5,-3],weather_code:[71,3],precipitation_probability_max:[30,20]},
      daily_units:{temperature_2m_min:"°C",temperature_2m_max:"°C"},
      hourly:{time:["2027-01-02T10:00","2027-01-02T11:00"],temperature_2m:[-5,-4],weather_code:[71,71]},
      hourly_units:{temperature_2m:"°C"}
    });
  }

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
// Weather is a deterministic route: no Groq or generic web search.
const weatherRequest=(prompt,request_id=crypto.randomUUID())=>call({...payload,request_id,prompt});
let priorModel=modelCalls.length,priorSearch=searchCalls; const catalogBefore=modelCatalogCalls; modelCatalogUnavailable=true;
const g0=geocoderCalls,f0=forecastCalls;
[status,answer]=await weatherRequest("Какая погода");
assert.equal(status,200);assert.match(answer.answer,/^Уточни город/);assert.equal(geocoderCalls,g0);assert.equal(forecastCalls,f0);assert.equal(modelCalls.length,priorModel);assert.equal(searchCalls,priorSearch);
[status,answer]=await weatherRequest("Киров");
assert.equal(status,200);assert.match(answer.answer,/несколько населённых пунктов/);assert.match(answer.answer,/Кировская область/);assert.match(answer.answer,/Калужская область/);assert.doesNotMatch(answer.answer,/Кировск,/);assert.equal(forecastCalls,f0);
const wId=crypto.randomUUID();
[status,answer]=await weatherRequest("Кировская область",wId);
assert.equal(status,200);assert.match(answer.answer,/^Погода: Киров, Кировская область, Россия/);assert.match(answer.answer,/-5 °C/);assert.match(answer.answer,/Open-Meteo/);assert.match(answer.answer,/2027-01-02 10:00/);assert.deepEqual(forecastCoordinates.at(-1),[58.6,49.6]);
const same=forecastCalls;
[status,answer]=await weatherRequest("Кировская область",wId);
assert.equal(status,200);assert.equal(forecastCalls,same);
[status,answer]=await call({action:"request_status",request_id:wId,thread_id:thread});
assert.equal(answer.state,"done");assert.match(answer.answer,/Кировская область/);
[status,answer]=await weatherRequest("а завтра?");
assert.equal(status,200);assert.match(answer.answer,/2027-01-03/);assert.match(answer.answer,/-9…-3 °C/);assert.deepEqual(forecastCoordinates.at(-1),[58.6,49.6]);
[status,answer]=await weatherRequest("погода в Кирове, Калужская область сегодня");
assert.equal(status,200);assert.match(answer.answer,/^Погода: Киров, Калужская область, Россия/);assert.deepEqual(forecastCoordinates.at(-1),[54.08,34.3]);
[status,answer]=await weatherRequest("погода в Туже");
assert.equal(status,200);assert.match(answer.answer,/^Погода: Тужа, Кировская область/);assert.deepEqual(forecastCoordinates.at(-1),[57.6,47.9]);
[status,answer]=await weatherRequest("Киров погода");
assert.equal(status,200);assert.match(answer.answer,/Уточни город/);
[status,answer]=await weatherRequest("Какая погода");
assert.equal(status,200);assert.match(answer.answer,/Уточни город/);
assert.equal(modelCalls.length,priorModel);
assert.equal(modelCatalogCalls,catalogBefore); modelCatalogUnavailable=false; const gthanks=geocoderCalls,fthanks=forecastCalls;
[status,answer]=await weatherRequest("спасибо большое");
assert.equal(status,200);assert.equal(geocoderCalls,gthanks);assert.equal(forecastCalls,fthanks);assert.ok(modelCalls.length>priorModel);
priorModel=modelCalls.length;priorSearch=searchCalls;
geocoderMode="empty";
[status,answer]=await weatherRequest("погода в Неизвестном");
assert.equal(status,200);assert.match(answer.answer,/не найдено точное совпадение/);assert.equal(forecastCalls,fthanks);assert.equal(modelCalls.length,priorModel);assert.equal(searchCalls,priorSearch);
geocoderMode="error";
[status,answer]=await weatherRequest("погода Киров, Кировская область");
assert.equal(status,200);assert.match(answer.answer,/Прогноз не выдан/);assert.equal(forecastCalls,fthanks);
geocoderMode="normal";forecastMode="error";
[status,answer]=await weatherRequest("погода Киров, Кировская область");
assert.equal(status,200);assert.match(answer.answer,/прогноз не придуман/);
forecastMode="empty";
[status,answer]=await weatherRequest("погода Киров, Кировская область");
assert.equal(status,200);assert.match(answer.answer,/прогноз не придуман/);
assert.equal(modelCalls.length,priorModel);assert.equal(searchCalls,priorSearch);
forecastMode="normal";
console.log("PASS: missing/ambiguous city, exact region, declension, weather follow-up, thank-you, replay, geocoder/forecast failures");

const newsId=crypto.randomUUID();
[status,answer]=await call({...payload,request_id:newsId,prompt:"1 новость Кирова сегодня"});assert.equal(status,200);assert.match(answer.answer,/Тестовая новость Кирова/);
const before=searchCalls;
[status,answer]=await call({...payload,request_id:newsId,prompt:"1 новость Кирова сегодня"});assert.equal(status,200);assert.equal(searchCalls,before);
const {request_id,...legacy}=payload;
[status,answer]=await call(legacy);assert.equal(status,200);
console.log("PASS: fallback, replay, status, conflict, failed request, memory, weather, news, legacy client");
