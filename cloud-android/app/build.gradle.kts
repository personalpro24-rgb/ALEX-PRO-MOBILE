import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    buildFeatures { buildConfig = true }
    namespace = "ru.alexpro.mobile"
    compileSdk = 35
    defaultConfig {
        applicationId = "ru.alexpro.mobile"
        minSdk = 26
        targetSdk = 35
        val supabaseUrl = providers.environmentVariable("ALEX_SUPABASE_URL").orElse("").get()
        val supabaseKey = providers.environmentVariable("ALEX_SUPABASE_PUBLISHABLE_KEY").orElse("").get()
        require(supabaseUrl.matches(Regex("https://[a-z0-9-]+[.]supabase[.]co"))) { "Set ALEX_SUPABASE_URL" }
        val isPublicKey = supabaseKey.startsWith("sb_publishable_") || runCatching {
            val payload = String(Base64.getUrlDecoder().decode(supabaseKey.split(".")[1]))
            Regex(""""role"\s*:\s*"anon"""").containsMatchIn(payload)
        }.getOrDefault(false)
        require(supabaseKey.matches(Regex("[A-Za-z0-9_.-]+")) && isPublicKey) { "Set Supabase public key, never a service key" }
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLIC_KEY", "\"$supabaseKey\"")
        versionCode = 3
        versionName = "1.1.0"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
