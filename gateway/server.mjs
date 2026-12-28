import http from 'node:http';
import { pathToFileURL } from 'node:url';

const ORIGIN = 'https://xomrrnbupctoqsnyport.supabase.co';
const MAX_REQUEST = 128 * 1024;
const MAX_RESPONSE = 1024 * 1024;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function allowed(method, url) {
  const keys = [...url.searchParams.keys()];
  switch (url.pathname) {
    case '/auth/v1/signup':
    case '/functions/v1/alex-chat':
      return method === 'POST' && !keys.length;
    case '/auth/v1/token':
      return method === 'POST' && keys.length === 1 && url.searchParams.get('grant_type') === 'refresh_token';
    case '/rest/v1/rpc/alex_chat_recover':
      return method === 'GET' && keys.length === 2 &&
        keys.includes('p_request') && keys.includes('p_thread') &&
        UUID.test(url.searchParams.get('p_request')) && UUID.test(url.searchParams.get('p_thread'));
    default:
      return false;
  }
}

async function boundedBody(stream, max) {
  if (!stream) return Buffer.alloc(0);
  const chunks = [];
  let size = 0;
  for await (const chunk of stream) {
    size += chunk.length;
    if (size > max) throw new RangeError('Body limit');
    chunks.push(Buffer.from(chunk));
  }
  return Buffer.concat(chunks, size);
}

function send(res, status, data, contentType = 'application/json; charset=utf-8') {
  if (res.destroyed || res.writableEnded) return;
  const body = Buffer.isBuffer(data) ? data : Buffer.from(JSON.stringify(data));
  res.writeHead(status, {
    'content-type': contentType, 'content-length': body.length,
    'cache-control': 'no-store, private', 'x-content-type-options': 'nosniff'
  });
  res.end(body);
}

// The upstream is fixed in production. Injection is available only to local tests.
export function createGateway(fetcher = fetch) {
  return http.createServer({ requestTimeout: 15000, headersTimeout: 10000 }, async (req, res) => {
    const abort = new AbortController();
    const timeout = setTimeout(() => abort.abort(), 65000);
    res.on('close', () => { if (!res.writableEnded) abort.abort(); });
    try {
      if (!req.url?.startsWith('/') || req.url.startsWith('//')) return send(res, 400, {error:'Bad request'});
      const url = new URL(req.url, ORIGIN);
      if (url.origin !== ORIGIN || url.hash) return send(res, 400, {error:'Bad request'});
      if (req.method === 'GET' && req.url === '/health') return send(res, 200, {ok:true, gateway:'alex-pro'});
      if (!allowed(req.method, url)) return send(res, 404, {error:'Not found'});
      const key = req.headers.apikey;
      const auth = req.headers.authorization;
      const needsAuth = !url.pathname.startsWith('/auth/');
      // Never use a server/service key or log/retain a user token.
      if (typeof key !== 'string' || !key.startsWith('sb_publishable_') || key.length > 200 ||
          (needsAuth && (typeof auth !== 'string' || !/^Bearer [A-Za-z0-9._-]+$/.test(auth) || auth.length > 8192)))
        return send(res, 401, {error:'Unauthorized'});
      if (req.method === 'POST' && !/^application\/json(?:\s*;|$)/i.test(req.headers['content-type'] || ''))
        return send(res, 415, {error:'JSON required'});
      let body;
      if (req.method === 'POST') {
        if (Number(req.headers['content-length']) > MAX_REQUEST) return send(res, 413, {error:'Request too large'});
        try { body = await boundedBody(req, MAX_REQUEST); } catch { return send(res, 413, {error:'Request too large'}); }
        try {
          const payload = JSON.parse(body);
          // Buffer a complete JSON response; never forward a partially received stream.
          if (url.pathname === '/functions/v1/alex-chat' && payload.action === 'chat') {
            if (!UUID.test(payload.request_id || '') || !UUID.test(payload.thread_id || ''))
              return send(res, 400, {error:'Request ID required'});
            payload.response_format = 'json';
            body = Buffer.from(JSON.stringify(payload));
          }
        } catch { return send(res, 400, {error:'Invalid JSON'}); }
      }
      const headers = {apikey:key, accept:'application/json','accept-encoding':'identity','cache-control':'no-store'};
      if (needsAuth) headers.authorization = auth;
      if (body) headers['content-type'] = 'application/json';
      const upstream = await fetcher(url, {method:req.method, headers, body, redirect:'error', signal:abort.signal});
      const result = await boundedBody(upstream.body, MAX_RESPONSE);
      // Do not forward cookies, user-controlled redirects, upstream connection headers or errors.
      if (!/^application\/(?:[a-z0-9.+-]*\+)?json\b/i.test(upstream.headers.get('content-type') || ''))
        return send(res, 502, {error:'Unexpected upstream response'});
      JSON.parse(result);
      return send(res, upstream.status, result);
    } catch {
      return send(res, abort.signal.aborted ? 504 : 502, {error:'Gateway unavailable'});
    } finally { clearTimeout(timeout); }
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  createGateway().listen(Number(process.env.PORT || 8080), '0.0.0.0');
}
