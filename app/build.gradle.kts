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


// Generate proper legacy and adaptive launcher icons from the official artwork.
val generateCodmLauncherIcons by tasks.registering {
    doLast {
        val encodedLogo = file("src/main/logo/codm_optimizer_logo.jpg.b64")
        if (!encodedLogo.exists()) throw GradleException("CODM Optimizer logo source is missing")
        val bytes = Base64.getDecoder().decode(encodedLogo.readText().trim())
        val source = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes))
            ?: throw GradleException("Could not decode CODM Optimizer logo")
        fun render(size: Int, safeInset: Boolean): java.awt.image.BufferedImage {
            val type = if (safeInset) java.awt.image.BufferedImage.TYPE_INT_ARGB else java.awt.image.BufferedImage.TYPE_INT_RGB
            val out = java.awt.image.BufferedImage(size, size, type)
            val graphics = out.createGraphics()
            if (safeInset) {
                graphics.composite = java.awt.AlphaComposite.Clear
                graphics.fillRect(0, 0, size, size)
                graphics.composite = java.awt.AlphaComposite.SrcOver
            } else {
                graphics.color = java.awt.Color(8, 3, 18)
                graphics.fillRect(0, 0, size, size)
            }
            val scale = if (safeInset) 0.68 else 1.0
            val w = (size * scale).toInt()
            val h = (size * scale).toInt()
            graphics.drawImage(source, (size-w)/2, (size-h)/2, w, h, null)
            graphics.dispose()
            return out
        }
        val foreground = file("src/main/res/drawable-nodpi/ic_launcher_foreground.png")
        foreground.parentFile.mkdirs()
        javax.imageio.ImageIO.write(render(512, true), "png", foreground)
        val sizes = mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)
        sizes.forEach { (density, size) ->
            val dir = file("src/main/res/mipmap-" + density)
            dir.mkdirs()
            javax.imageio.ImageIO.write(render(size, false), "png", file(dir, "ic_launcher.png"))
            javax.imageio.ImageIO.write(render(size, false), "png", file(dir, "ic_launcher_round.png"))
        }
        val adaptiveDir = file("src/main/res/mipmap-anydpi-v26")
        adaptiveDir.mkdirs()
        val adaptive = """<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/launcher_icon_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>"""
        file(adaptiveDir, "ic_launcher.xml").writeText(adaptive)
        file(adaptiveDir, "ic_launcher_round.xml").writeText(adaptive)
        val colors = file("src/main/res/values/launcher_icon_colors.xml")
        colors.parentFile.mkdirs()
        colors.writeText("""<resources><color name="launcher_icon_background">#080312</color></resources>""")
    }
}
tasks.named("preBuild").configure { dependsOn(generateCodmLauncherIcons) }
