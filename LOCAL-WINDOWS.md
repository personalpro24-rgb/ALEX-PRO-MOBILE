# Local Windows builds

This branch is derived from release-3.1, with no GitHub Actions workflows. Use GitHub PRO Desktop integration for ALEX PRO MOBILE. Android project: `android/`. JDK 17, Gradle 8.9, Android SDK 35, build-tools 35, Python 3.11. The APK signature key is created and stored on the Windows PC, not in GitHub. Releases must contain `ALEX-PRO-Mobile-<code>.apk` and `version.json`, tag `v<version>`. Never delete the installed app until its chat data is backed up; a new signing key cannot upgrade the old signature in place. Groq/Supabase configuration is unchanged.
