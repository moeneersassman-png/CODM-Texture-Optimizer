plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.nova.codmoptimizer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nova.codmoptimizer"
        minSdk = 24
        targetSdk = 35
        versionCode = 14
        versionName = "1.14"
    }

    signingConfigs {
        create("release") { storeFile = file("release-key.jks"); storePassword = System.getenv("RELEASE_STORE_PASSWORD"); keyAlias = System.getenv("RELEASE_KEY_ALIAS"); keyPassword = System.getenv("RELEASE_KEY_PASSWORD") }
    }
    buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("release"); isMinifyEnabled = false } }
    buildFeatures { aidl = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("androidx.core:core:1.13.1")
}
