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
