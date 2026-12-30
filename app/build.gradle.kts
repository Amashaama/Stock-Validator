plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.arobapos.stockvalidator"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.arobapos.stockvalidator"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        // Optional secret phone key built into the APK: gradlew assembleDebug -PphoneKey=...
        buildConfigField("String", "PHONE_KEY", "\"${(project.findProperty("phoneKey") as String?) ?: ""}\"")
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    androidResources { noCompress += "db" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    val camerax = "1.6.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    // Bundled ML Kit model: works fully offline, no Play services download
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
}
