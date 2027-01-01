# Local Windows builds

This branch is derived from release-3.1, with no GitHub Actions workflows. Use GitHub PRO Desktop integration for ALEX PRO MOBILE. Android project: `android/`. JDK 17, Gradle 8.9, Android SDK 35, build-tools 35, Python 3.11. The APK signature key is created and stored on the Windows PC, not in GitHub. Releases must contain `ALEX-PRO-Mobile-<code>.apk` and `version.json`, tag `v<version>`. Never delete the installed app until its chat data is backed up; a new signing key cannot upgrade the old signature in place. Groq/Supabase configuration is unchanged.


## 3.2.0 — stability update

Android build remains `android/` on branch `local-windows` (no Actions).
The existing local signing configuration is not changed. Do not generate a
second key or uninstall the current app. The desktop auto-publisher still
checks the APK signature and generates the same release manifest.

**Before publishing Android 3.2.0:** deploy the updated
`supabase/functions/alex-chat/index.ts` to the existing Supabase Edge Function
`alex-chat`. Keep the existing function authorization configuration and
secrets, the existing service-role access, tables and RPCs. No new SQL
migration or key rotation is required. Back up the current deployed code first.
The function uses existing `alex_chat_requests` / `alex_chat_turns` columns
and `alex_chat_reserve` / `alex_chat_finish_usage` RPCs. Verify they are present
in the deployed project before deployment.

Live smoke check before release: anonymous authentication, list models,
fast/auto/smart chat, request_status and replay with the same request_id,
memory_get, and delete an isolated test thread. Verify both history and one
stored turn after replay. Check logs for a provider failure/busy/limit response.
Never use a real user's conversation for testing.
Run the offline server test on Node 24:
`node --experimental-strip-types supabase/tests/alex-chat.test.mjs`.
The Android client retries once only when safe; on legacy server deployments
that cannot confirm request state it does not blindly repeat ambiguous requests.

2026-12-28: the merged function was deployed to the existing Supabase
project without changing authentication, secrets, database schema, or other
functions. The live deployment already contained Tavily search, verified
news, Open-Meteo weather and automatic memory; these features are retained.
The previous deployed source was backed up separately before replacement.

Live smoke tests passed: anonymous auth, active model list (GPT-OSS 20B and
120B), fast/auto/smart response, same-request replay, request_status,
memory_get, exact 3-turn history (no duplicates), and deletion of the isolated
test thread. Offline tests also cover provider failure/fallback, memory fact
storage, weather/news and a legacy client. The earlier intermittent phone
timeout could not be reproduced. Run local Android unit tests and release
assembly on the PC before publication; no GitHub Actions are required.

### 3.2.0 — Wi-Fi transport recovery

Observed: on the affected phone an auth signup reached Supabase (HTTP 200)
but no subsequent alex-chat call appeared in the inspected logs; other
users report the same Wi-Fi/mobile distinction. From the available test
network, DNS A records resolved (no AAAA returned) and HTTPS auth health
returned 200 with HTTP/1.1 and HTTP/2. This does not isolate the affected
Wi-Fi routing, DNS, IPv6, TLS or HTTP fault.

Android now prefers HTTP/1.1 with IPv4-first **system** DNS for Wi-Fi/VPN,
retaining IPv6 candidates. Cellular defaults to standard negotiation.
Independent connection pools, network-change eviction and one alternate
transport retry for pre-send failures or server-confirmed chat recovery
avoid unsafe duplicate POSTs. Both transports use the original HTTPS host,
Android's routing/VPN and normal certificate/hostname verification.
No hardcoded addresses, external resolver, proxy relay, signing or
updater change. The working transport is remembered only on the current
network. Authorization requests are not blindly repeated after transmission.
Error messages show DNS/TCP/TLS/HTTP stage, and the chat/voice UI shows
connection progress. Cancel also stops an in-flight authorization request.

Before release, run `gradle -p android :app:testDebugUnitTest :app:assembleRelease`
on the existing Windows build environment. Install over 3.1 with the same
local signing key. Test a new/existing session, text and voice, history,
delete, memory and auto-update on affected Wi-Fi (with/without VPN) and
mobile data. Report exact stage if an affected network still fails.

### Publication follow-up

3.2.0 uses versionCode 33 instead of 32 to avoid an equal-code collision with locally built 3.1.5 installations (which may already carry code 32). Rebuild, install/test with the existing local signing key, then explicitly enable the first publication if rotation is required. Do not remove the installed app on signature mismatch. The current public reference is v3.1.4; publication must produce v3.2.0 with ALEX-PRO-Mobile-33.apk and version.json. No key change or GitHub Actions.

### 3.2.1 / code 34 — lost response recovery
Live gateway logs on 28 December showed successful alex-chat invocations and
successful alex_chat_finish_usage RPCs despite reported client read failures.
3.2.0 already requested JSON; SSE was only a compatibility reader.
3.2.1 explicitly requests uncompressed JSON, buffers JSON or legacy SSE until
complete, limits body reads after response headers, then queries a separate
read-only PostgREST RPC via GET on the same HTTPS origin. It changes transport
if necessary, retrieves only the authenticated user's exact request and
never regenerates with a new request ID. Two consecutive missing statuses
may trigger one same-ID replay; pending or ambiguous states cannot.
The recovery RPC migration is installed on the existing Supabase project.
No underlying table grants, auth settings, keys or provider secrets changed.
No external relay is enabled; this does not cover a total outage of the
Supabase hostname. Test affected Wi-Fi and cellular on real Android before
publication. The current public reference remains v3.1.4.


### 3.2.2 / code 35 — independent HTTPS gateway (2027-01-01)

- Fixed owner-controlled Cloudflare Worker origin:
  `https://alex-pro-gateway.personalpro24.workers.dev`. Wi-Fi/VPN prefers
  this route, cellular prefers direct Supabase. Each has independent connection
  pools, standard TLS verification, no redirects and no automatic OkHttp POST
  replay. A cached working route is scoped to the current Android network.
- Both routes use the original encrypted session and exact same request UUID.
  Ambiguous chat responses use the authenticated read-only recovery RPC first.
  A resend uses the same UUID only after two consecutive confirmed missing
  states; pending never permits a resend. Auth and memory/delete mutations
  are not blindly repeated after transmission.
- The active original Worker was tested with an isolated anonymous identity:
  health, rejection of unauthorized calls and unrelated paths, signup,
  refresh (same identity), chat JSON, recovery over both origins, same-ID
  replay, unauthorized recovery and deletion of the test thread all passed.
  The actual phone Wi-Fi test is still required.
- Before a public release, replace the original Worker code with
  `gateway/worker.mjs` (Cloudflare Workers → alex-pro-gateway → Edit code →
  Deploy). Its /health must report version 2. This candidate restricts the
  project key, methods, query parameters, anonymous auth, request/response
  sizes and chat UUIDs, buffers valid JSON and turns off caching. Unit tests:
  `node --test gateway/worker.test.mjs`. Disable sensitive request logging
  and use signup rate limiting if available. The Worker handles bearer tokens
  and chat in transit; never put Groq or service-role credentials there.
  Re-run the isolated live checks after replacing the Worker.
- Build on PC using GitHub PRO Desktop (project ALEX-PRO-MOBILE, local-windows,
  android/). Disable publication, keep the same existing local signing key,
  run Gradle unit tests and assembleRelease. Install code 35 over the existing
  app; do not uninstall or rotate the key. Test text, voice, existing history,
  memory, deletion and Wi-Fi with/without VPN plus mobile data. Only then enable
  publication; APK name ALEX-PRO-Mobile-35.apk, tag v3.2.2 and version.json.
  No GitHub Actions. The Android SDK is not present in the editing environment.
