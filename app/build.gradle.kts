plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services") // reads app/google-services.json (Firebase project safe-heaven-cde21)
}

android {
    namespace = "lk.safeheaven"
    compileSdk = 34

    defaultConfig {
        applicationId = "lk.safeheaven"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0-prototype"

        // Supabase values come from local.properties / env so no secrets live in git.
        fun prop(name: String): String =
            (project.findProperty(name) as String?)
                ?: System.getenv(name)
                ?: rootProject.file("local.properties").takeIf { it.exists() }?.readLines()
                    ?.firstOrNull { it.startsWith("$name=") }?.substringAfter("=")
                ?: ""
        buildConfigField("String", "SUPABASE_URL", "\"${prop("SUPABASE_URL")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${prop("SUPABASE_ANON_KEY")}\"")
        // Netlify site with track.html / haven.html, e.g. https://safe-heaven-lk.netlify.app
        buildConfigField("String", "TRACK_URL", "\"${prop("TRACK_URL")}\"")
        // Safe Heaven's SMS number (provider forwards texts to the sms-inbound function); offline SOS texts go here.
        buildConfigField("String", "SMS_GATEWAY_NUMBER", "\"${prop("SMS_GATEWAY_NUMBER").filter { it.isDigit() || it == '+' }}\"")
    }

    buildTypes {
        debug { isMinifyEnabled = false }
        release {
            // Shrinks the APK (unused icons, classes and resources removed). Test this build on the phone before the final.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug") // prototype: installable release build
        }
        // Gateway edition, only for the phone that forwards members' offline SOS texts. It alone asks to receive
        // SMS (src/gateway/AndroidManifest.xml): Google Play Protect blocks sideloaded apps that ask for that,
        // so the edition everyone installs must not. Build with :app:assembleGateway.
        create("gateway") {
            initWith(getByName("debug"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // The in-app language picker needs Sinhala and Tamil inside every install, not split out per language.
    bundle { language { enableSplit = false } }
}

dependencies {
    implementation(project(":core"))

    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.5")
    implementation("androidx.core:core-ktx:1.13.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // CameraX + bundled (offline) ML Kit Latin text recognition v2
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.maps.android:android-maps-utils:3.8.2") // PolyUtil
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.osmdroid:osmdroid-android:6.1.20") // keyless OpenStreetMap map view
    implementation("com.google.firebase:firebase-messaging:24.1.0") // instant "SOS nearby" pushes to volunteers
}
