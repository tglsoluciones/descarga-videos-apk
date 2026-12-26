import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val firma = Properties().apply {
    val f = rootProject.file("firma.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.tgl.descargavideos"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tgl.descargavideos"
        minSdk = 24
        targetSdk = 35
        versionCode = 7
        versionName = "1.6"
        // Rama "apk" del repositorio público: ahí están la última APK y version.json, de donde sale el aviso de versión nueva.
        buildConfigField(
            "String", "AVISO_URL",
            "\"https://raw.githubusercontent.com/tglsoluciones/descarga-videos-apk/apk/version.json\"",
        )
        ndk { abiFilters += (project.findProperty("abis") as String? ?: "arm64-v8a,armeabi-v7a").split(",") }
    }
    signingConfigs {
        if (firma.isNotEmpty()) create("release") {
            storeFile = file(firma.getProperty("archivo"))
            storePassword = firma.getProperty("clave")
            keyAlias = firma.getProperty("alias")
            keyPassword = firma.getProperty("clave")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    // yt-dlp y ffmpeg se ejecutan como programas, así que deben quedar extraídos en disco.
    packaging { jniLibs { useLegacyPackaging = true } }
    // GitHub no acepta archivos de más de 100 MiB: los textos de Material y Media3 van solo en español e inglés.
    androidResources { localeFilters += listOf("es", "es-rUS", "b+es+419", "en") }
    buildFeatures { viewBinding = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
}
