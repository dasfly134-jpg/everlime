plugins {
    id("com.android.application")
    id("com.google.gms.google-services")
}

val gsJson = file("google-services.json")
if (!gsJson.exists()) {
    val example = file("google-services.json.example")
    if (example.exists()) {
        example.copyTo(gsJson, overwrite = false)
        logger.warn("google-services.json created from example — replace with Firebase file.")
    } else {
        throw GradleException("Missing app/google-services.json")
    }
}

val proxyUrl = (project.findProperty("PROXY_BASE_URL") as String?)?.trim().orEmpty()
if (proxyUrl.isEmpty()) {
    throw GradleException("PROXY_BASE_URL empty — run scripts/fill-client-config.ps1")
}

android {
    namespace = "everlimetests.ru"
    compileSdk = 36

    defaultConfig {
        applicationId = "everlimetests.ru"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "FIREBASE_DB_URL", "\"${project.findProperty("FIREBASE_DB_URL") ?: ""}\"")
        buildConfigField("String", "SUPABASE_URL", "\"${project.findProperty("SUPABASE_URL") ?: ""}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${project.findProperty("SUPABASE_ANON_KEY") ?: ""}\"")
        buildConfigField("String", "RESEND_API_KEY", "\"${project.findProperty("RESEND_API_KEY") ?: ""}\"")
        buildConfigField("String", "METERED_TURN_USER", "\"${project.findProperty("METERED_TURN_USER") ?: ""}\"")
        buildConfigField("String", "METERED_TURN_CREDENTIAL", "\"${project.findProperty("METERED_TURN_CREDENTIAL") ?: ""}\"")
        buildConfigField("String", "PROXY_BASE_URL", "\"$proxyUrl\"")
        buildConfigField("String", "PROXY_API_SECRET", "\"${project.findProperty("PROXY_API_SECRET") ?: ""}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildToolsVersion = "36.1.0"
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.constraintlayout)
    implementation(libs.firebase.auth)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.firebase.database)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
    implementation(platform("com.google.firebase:firebase-bom:34.9.0"))
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-auth:24.0.1")
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.0")
    implementation("com.google.firebase:firebase-database:22.0.1")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("io.getstream:stream-webrtc-android:1.3.8")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.android.billingclient:billing:6.2.1")
    implementation("androidx.browser:browser:1.8.0")

    val cameraxVersion = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")
    implementation("androidx.camera:camera-video:$cameraxVersion")
}
