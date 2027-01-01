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
        ndk { abiFilters += "arm64-v8a" }
        buildConfigField("String", "SUPABASE_URL", "\"https://xomrrnbupctoqsnyport.supabase.co\"")
        buildConfigField("String", "SUPABASE_GATEWAY_URL", "\"https://alex-pro-gateway.personalpro24.workers.dev\"")
        buildConfigField("String", "SUPABASE_PUBLIC_KEY", "\"sb_publishable_ghZfc_5KbYXRwUaH6-VdUg_XVEzgAyI\"")
        versionCode = 35
        versionName = "3.2.2"
    }
    packaging { jniLibs { pickFirsts += "**/libc++_shared.so" } }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(files("libs/sherpa-onnx.aar"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    // Use a real JSON implementation in local JVM tests; Android's org.json stubs throw "not mocked".
    testImplementation("org.json:json:20240303")
    debugImplementation("androidx.compose.ui:ui-tooling")
}



