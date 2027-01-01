// Cloudflare Worker for ALEX PRO. Only the existing project's public key.
const UPSTREAM = "https://xomrrnbupctoqsnyport.supabase.co";
const PUBLIC_KEY = "sb_publishable_ghZfc_5KbYXRwUaH6-VdUg_XVEzgAyI";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const MAX_REQUEST = 128 * 1024;
const MAX_RESPONSE = 1024 * 1024;
const responseHeaders = { "Content-Type":"application/json; charset=utf-8",
  "Cache-Control":"no-store, private", "X-Content-Type-Options":"nosniff" };
const reply = (status, data) => new Response(JSON.stringify(data), {status, headers: responseHeaders});

async function bounded(body, limit) {
  if (!body) return new Uint8Array();
  const reader = body.getReader(), chunks = [];
  let size = 0;
  try {
    while (true) {
      const {done, value} = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > limit) { await reader.cancel(); throw new RangeError("limit"); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  return bytes;
}

function createWorker(upstreamFetch = fetch) {
  return { async fetch(request) {
    const url = new URL(request.url);
    const path = url.pathname;
    const method = request.method;
    const params = [...url.searchParams.keys()];
    if (path === "/health" && method === "GET" && !params.length)
      return reply(200,{status:"ok", version:2});
    const authPath = path === "/auth/v1/signup" || path === "/auth/v1/token";
    const recovery = path === "/rest/v1/rpc/alex_chat_recover";
    const valid =
      (method === "POST" && (path === "/auth/v1/signup" || path === "/functions/v1/alex-chat") && !params.length) ||
      (method === "POST" && path === "/auth/v1/token" && params.length === 1 && url.searchParams.get("grant_type") === "refresh_token") ||
      (method === "GET" && recovery && params.length === 2 && params.includes("p_request") && params.includes("p_thread") &&
        UUID.test(url.searchParams.get("p_request") || "") && UUID.test(url.searchParams.get("p_thread") || ""));
    if (!valid) return reply(403,{error:"Forbidden"});
    const key = request.headers.get("apikey");
    const authorization = request.headers.get("authorization");
    if (key !== PUBLIC_KEY || (!authPath && (!authorization || authorization.length > 8192 ||
      !/^Bearer [A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/.test(authorization))))
      return reply(401,{error:"Unauthorized"});
    const headers = {"apikey":PUBLIC_KEY, "Accept":"application/json", "Accept-Encoding":"identity", "Cache-Control":"no-store"};
    if (!authPath) headers.Authorization = authorization;
    let body;
    if (method === "POST") {
      if (!/^application\/json(?:\s*;|$)/i.test(request.headers.get("content-type") || ""))
        return reply(415,{error:"JSON required"});
      if (Number(request.headers.get("content-length")) > MAX_REQUEST)
        return reply(413,{error:"Request too large"});
      let data;
      try { data = await bounded(request.body, MAX_REQUEST); }
      catch { return reply(413,{error:"Request too large"}); }
      let payload;
      try { payload = JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(data)); }
      catch { return reply(400,{error:"Invalid JSON"}); }
      if (!payload || typeof payload !== "object" || Array.isArray(payload))
        return reply(400,{error:"Invalid JSON"});
      if (path === "/auth/v1/signup" && Object.keys(payload).length)
        return reply(400,{error:"Anonymous signup only"});
      if (path === "/auth/v1/token" && (Object.keys(payload).length !== 1 ||
        typeof payload.refresh_token !== "string" || !payload.refresh_token))
        return reply(400,{error:"Invalid refresh"});
      if (path === "/functions/v1/alex-chat" && payload.action === "chat") {
        if (!UUID.test(payload.request_id || "") || !UUID.test(payload.thread_id || ""))
          return reply(400,{error:"Request ID required"});
        payload.response_format = "json";
      }
      body = JSON.stringify(payload);
      headers["Content-Type"] = "application/json";
    }
    try {
      const upstream = await upstreamFetch(UPSTREAM + path + url.search, {
        method, headers, body, redirect:"error", signal:AbortSignal.timeout(65000)
      });
      if (!/^application\/(?:[a-z0-9.+-]*\+)?json\b/i.test(upstream.headers.get("content-type") || ""))
        return reply(502,{error:"Unexpected upstream response"});
      const bytes = await bounded(upstream.body, MAX_RESPONSE);
      JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(bytes));
      return new Response(bytes,{status:upstream.status,headers:responseHeaders});
    } catch { return reply(502,{error:"Gateway connection failed"}); }
  }};
}
export default { fetch(request) { return createWorker(fetch).fetch(request); } };
