import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.chaquopy)
}

// Release signing comes from keystore.properties at the root, which is never committed. Without it
// the release build is unsigned and won't install over the published app.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) } }

android {
    namespace = "com.verza"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        // Same id and key as the old app, so this installs over it and finds its library.
        applicationId = "com.verza"
        minSdk = 26
        targetSdk = 35
        versionCode = 124
        versionName = "2.14.0"
        // Chaquopy ships Python per ABI. 3.11 is the newest with a 32-bit build; 3.12+ would drop
        // armeabi-v7a phones, which ran Verza before since it had no native code.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64") }
    }

    // An APK per ABI as well as the universal one: Python and LiteRT are native, so the universal APK
    // carries three copies of each and a phone uses one (68 MB against 39 for arm64-v8a alone).
    // The updater takes the one for its ABI. A 2.8.0 install takes the first .apk a release lists, and
    // GitHub lists them by name, so the universal one is "-all": it sorts before every ABI's.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    signingConfigs {
        if (keystoreFile.exists()) create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystoreFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipeExtractor calls Java APIs Android only has from 13 (URLDecoder.decode with a Charset).
        // Without this every stream lookup throws below 13 and nothing plays.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
}

ksp { arg("room.generateKotlin", "true") }

kotlin {
    // The expressive components are all still marked experimental.
    compilerOptions.optIn.addAll("androidx.compose.material3.ExperimentalMaterial3Api", "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
}

// The release APKs as they are published: Verza-vX-all.apk and one per ABI. AGP 9 has no way to name
// an output, so they are renamed once built.
val apkVersion = android.defaultConfig.versionName
tasks.matching { it.name == "assembleRelease" }.configureEach {
    val dir = layout.buildDirectory.dir("outputs/apk/release")
    doLast {
        dir.get().asFile.listFiles { f -> f.name.startsWith("app-") && f.name.endsWith("-release.apk") }?.forEach { f ->
            val abi = f.name.removePrefix("app-").removeSuffix("-release.apk").let { if (it == "universal") "all" else it }
            f.renameTo(File(f.parentFile, "Verza-v$apkVersion-$abi.apk"))
        }
    }
}

// The Nicotine+ core (src/main/python) for Soulseek downloads, data/downloads/Soulseek.kt
// A Python 3.11 here (`buildPython=` in local.properties) compiles the .py files at build time; without one
// they ship as source and each phone compiles them the first time Soulseek starts.
val localPython = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
    .getProperty("buildPython")
chaquopy { defaultConfig { version = "3.11"; localPython?.let { buildPython(it) } } }

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation(libs.litert)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.materialkolor)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.datastore)
    implementation(libs.palette)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.okhttp)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.guava)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.newpipe)

    testImplementation(libs.junit)
}
