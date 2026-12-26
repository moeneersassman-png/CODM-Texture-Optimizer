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
        versionCode = 17
        versionName = "1.17"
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


// Decode the supplied logo and generate legacy plus adaptive launcher icon resources.
val generateCodmLauncherIcons by tasks.registering {
    doLast {
        val encodedLogo = file("src/main/logo/codm_optimizer_logo.jpg.b64")
        if (!encodedLogo.exists()) throw GradleException("CODM Optimizer logo source is missing")
        val logoBytes = Base64.getDecoder().decode(encodedLogo.readText().trim())

        val drawableDir = file("src/main/res/drawable-nodpi")
        drawableDir.mkdirs()
        file("src/main/res/drawable-nodpi/codm_optimizer_logo.jpg").writeBytes(logoBytes)

        listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi").forEach { density ->
            val iconDir = file("src/main/res/mipmap-" + density)
            iconDir.mkdirs()
            file("src/main/res/mipmap-" + density + "/ic_launcher.jpg").writeBytes(logoBytes)
            file("src/main/res/mipmap-" + density + "/ic_launcher_round.jpg").writeBytes(logoBytes)
        }

        val adaptiveDir = file("src/main/res/mipmap-anydpi-v26")
        adaptiveDir.mkdirs()
        val adaptiveXml = """<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/launcher_icon_background" />
    <foreground android:drawable="@drawable/codm_optimizer_logo" />
</adaptive-icon>"""
        file("src/main/res/mipmap-anydpi-v26/ic_launcher.xml").writeText(adaptiveXml)
        file("src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml").writeText(adaptiveXml)

        val valuesDir = file("src/main/res/values")
        valuesDir.mkdirs()
        file("src/main/res/values/launcher_icon_colors.xml").writeText(
            """<resources><color name="launcher_icon_background">#080312</color></resources>"""
        )
    }
}
tasks.named("preBuild").configure { dependsOn(generateCodmLauncherIcons) }
