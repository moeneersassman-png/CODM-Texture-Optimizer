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
        versionCode = 16
        versionName = "1.16"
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


// Generate Android adaptive and legacy launcher icon resources from the original logo.
val generateCodmLauncherIcons by tasks.registering {
    dependsOn(decodeCodmLogo)
    doLast {
        val sourceLogo = file("src/main/res/drawable-nodpi/codm_optimizer_logo.jpg")
        if (!sourceLogo.exists()) throw GradleException("Decoded CODM Optimizer logo is missing")
        val logoBytes = sourceLogo.readBytes()
        val densities = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
        densities.forEach { density ->
            val dir = file("src/main/res/mipmap-" + density)
            dir.mkdirs()
            java.io.File(dir, "ic_launcher.jpg").writeBytes(logoBytes)
            java.io.File(dir, "ic_launcher_round.jpg").writeBytes(logoBytes)
        }
        val adaptiveDir = file("src/main/res/mipmap-anydpi-v26")
        adaptiveDir.mkdirs()
        val adaptive = """<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/launcher_icon_background" />
    <foreground android:drawable="@drawable/codm_optimizer_logo" />
</adaptive-icon>"""
        java.io.File(adaptiveDir, "ic_launcher.xml").writeText(adaptive)
        java.io.File(adaptiveDir, "ic_launcher_round.xml").writeText(adaptive)
        val valuesDir = file("src/main/res/values")
        valuesDir.mkdirs()
        java.io.File(valuesDir, "launcher_icon_colors.xml").writeText(
            """<resources><color name="launcher_icon_background">#080312</color></resources>"""
        )
    }
}
tasks.named("preBuild").configure { dependsOn(generateCodmLauncherIcons) }
