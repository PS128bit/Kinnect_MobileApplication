import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("com.google.gms.google-services")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.teamsupernova.i230853_i230707"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.teamsupernova.i230853_i230707"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "AGORA_APP_ID", "\"${localProps.getProperty("agora.appId", "")}\"")
        buildConfigField("String", "AGORA_APP_CERTIFICATE", "\"${localProps.getProperty("agora.appCertificate", "")}\"")
        // Address of the PHP web services (XAMPP on the laptop). Set api.baseUrl in local.properties,
        // e.g. http://192.168.1.5/kinnect/ — 10.0.2.2 is the laptop as seen from the Android emulator.
        buildConfigField("String", "API_BASE_URL", "\"${localProps.getProperty("api.baseUrl", "http://10.0.2.2/kinnect/")}\"")
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    // Firebase
    implementation(platform("com.google.firebase:firebase-bom:32.8.1"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-messaging")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("io.agora.rtc:full-rtc-basic:4.5.0")

    // Web services, image loading, background sync and the encrypted session token
    implementation("com.android.volley:volley:1.2.1")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("androidx.work:work-runtime:2.9.1")
    implementation("androidx.security:security-crypto:1.0.0")


    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.camera.view)
}