import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keyprops = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val relstore = keyprops.getProperty("storeFile") ?: System.getenv("GREED_KEYSTORE")
val relpass = keyprops.getProperty("storePassword") ?: System.getenv("GREED_KEYSTORE_PASS")
val relalias = keyprops.getProperty("keyAlias") ?: System.getenv("GREED_KEY_ALIAS")
val relkeypass = keyprops.getProperty("keyPassword") ?: System.getenv("GREED_KEY_PASS")
val hasrelsign = !relstore.isNullOrBlank() && !relpass.isNullOrBlank() && !relalias.isNullOrBlank() && !relkeypass.isNullOrBlank()

android {
    namespace = "com.greedconnection"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.greedconnection"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.5"
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("src/main/androidmanifest.xml")
        }
    }

    signingConfigs {
        if (hasrelsign) {
            create("release") {
                storeFile = rootProject.file(relstore!!)
                storePassword = relpass
                keyAlias = relalias
                keyPassword = relkeypass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasrelsign) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguardrules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            )
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("in.dragonbra:javasteam:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("com.google.protobuf:protobuf-java:4.31.1")
    implementation("com.github.luben:zstd-jni:1.5.7-6@aar")
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-jdk8:1.9.0")
}
