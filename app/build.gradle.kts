import java.util.Base64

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
        versionCode = 15
        versionName = "1.15"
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


// Decode the checked-in base64 logo into Android's drawable resources before resource processing.
val decodeCodmLogo by tasks.registering {
    doLast {
        val encodedLogo = file("src/main/logo/codm_optimizer_logo.jpg.b64")
        val outputLogo = file("src/main/res/drawable-nodpi/codm_optimizer_logo.jpg")
        if (!encodedLogo.exists()) throw GradleException("CODM Optimizer logo source is missing")
        outputLogo.parentFile.mkdirs()
        outputLogo.writeBytes(Base64.getDecoder().decode(encodedLogo.readText().trim()))
    }
}
tasks.named("preBuild").configure { dependsOn(decodeCodmLogo) }
