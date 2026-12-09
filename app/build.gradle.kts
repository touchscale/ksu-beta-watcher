plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersionName = (project.findProperty("appVersionName") ?: "1.1.0").toString()
val appVersionCode = (project.findProperty("appVersionCode") ?: "2").toString().toInt()

val ksStoreFile = project.findProperty("ksStoreFile") as String?
val ksStorePassword = project.findProperty("ksStorePassword") as String?
val ksKeyAlias = project.findProperty("ksKeyAlias") as String?
val ksKeyPassword = project.findProperty("ksKeyPassword") as String?
val useKeystore = ksStoreFile != null && File(ksStoreFile).exists()

android {
    namespace = "com.ksu.betawatch"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.ksu.betawatch"
        minSdk = 33
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("release") {
            if (useKeystore) {
                storeFile = file(ksStoreFile!!)
                storePassword = ksStorePassword
                keyAlias = ksKeyAlias
                keyPassword = ksKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (useKeystore) signingConfig = signingConfigs.getByName("release")
        }
        getByName("release") {
            if (useKeystore) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("KSUBetaWatcher-v$appVersionName.apk")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jsoup:jsoup:1.17.2")
    implementation(files("libs/astraisland-sdk-0.1.3.aar"))

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")

    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-nav-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc05")
}
