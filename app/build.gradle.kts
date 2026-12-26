import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val launcherIconVersion = 21
val launcherIconName = "ic_launcher_v$launcherIconVersion"
val launcherRoundIconName = "ic_launcher_round_v$launcherIconVersion"

android {
    namespace = "com.nova.codmoptimizer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nova.codmoptimizer"
        minSdk = 24
        targetSdk = 35
        versionCode = launcherIconVersion
        versionName = "1.21"
    }

    signingConfigs {
        create("release") {
            storeFile = file("release-key.jks")
            storePassword = System.getenv("RELEASE_STORE_PASSWORD")
            keyAlias = System.getenv("RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
        }
    }
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
    buildFeatures { aidl = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("androidx.core:core:1.13.1")
}

// Generate a NEW resource name for each release so launchers can detect icon changes.
val generateCodmLauncherIcons by tasks.registering {
    doLast {
        val encodedLogo = file("src/main/logo/codm_optimizer_logo.jpg.b64")
        if (!encodedLogo.exists()) throw GradleException("CODM Optimizer logo source is missing")
        val logoBytes = Base64.getDecoder().decode(encodedLogo.readText().trim())

        val drawableDir = file("src/main/res/drawable-nodpi")
        drawableDir.mkdirs()
        file("src/main/res/drawable-nodpi/codm_optimizer_logo_v$launcherIconVersion.jpg").writeBytes(logoBytes)

        listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi").forEach { density ->
            val iconDir = file("src/main/res/mipmap-" + density)
            iconDir.mkdirs()
            file("src/main/res/mipmap-" + density + "/" + launcherIconName + ".jpg").writeBytes(logoBytes)
            file("src/main/res/mipmap-" + density + "/" + launcherRoundIconName + ".jpg").writeBytes(logoBytes)
        }

        // Use density-specific legacy bitmap launcher icons. This avoids adaptive-icon
        // foreground masking/inset incompatibilities on some Huawei launchers.
        // Deliberately do not generate mipmap-anydpi-v26 XML resources.

    }
}
tasks.named("preBuild").configure { dependsOn(generateCodmLauncherIcons) }
