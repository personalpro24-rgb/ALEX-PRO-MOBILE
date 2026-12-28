# ALEX PRO — candidate independent HTTPS gateway

This is a **staged, not deployed** Node 22+ service for the existing Supabase
project. It does not replace Groq, Supabase Auth, the database, limits, memory,
weather, search, request IDs, or the APK signature. It routes only the existing
anonymous signup/refresh, alex-chat POST and read-only recovery RPC. All calls
still require the existing public project key and, where required, the
existing user JWT. No service-role key, Groq key, or other secret is needed.

Run locally: `node --test gateway/server.test.mjs`, then
`PORT=8080 node gateway/server.mjs`. The process is HTTP behind a trusted
hosting provider's HTTPS reverse proxy. Do not expose port 8080 directly.
Use a provider/domain with a genuinely different network route from
Supabase, standard valid TLS, inbound rate limits (especially signup), and
no request/response body, query or authorization logging. Disable caching.
Check the provider's privacy terms before routing actual users: the relay
handles chat content and session tokens in memory. Configure automatic
restart and a health check at /health. No Actions needed.

Before Android changes: deploy the service to an account controlled by the
owner. On the affected phone's Wi-Fi, test the relay health endpoint and
compare with Supabase directly; then test with an isolated anonymous identity
against the relay. Verify auth, model response, same-ID recovery, history and
cross-user rejection. If the relay network is also affected, choose a
different trusted provider. Never send real user tokens to an unverified
host. The Android app must pin the verified HTTPS origin in build config,
keep normal TLS checks, preserve the current JWT/refresh token and request
ID, and prefer the proven route on each network. Avoid uncertain signup or
refresh replay. No APK or public release until device testing succeeds.
