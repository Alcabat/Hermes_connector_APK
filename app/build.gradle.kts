import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

/** Version affichée de l'appli : reprise dans le nom des APK (HermesConnector-<version>-release.apk). */
val appVersion = "1.16.1"

base {
    archivesName.set("HermesConnector-$appVersion")
}

/**
 * Clé de signature des APK release, jamais dans le dépôt. Lue dans les variables d'environnement
 * (CI : secrets GitHub) ou dans keystore.properties (ignoré par git) :
 * HERMES_KEYSTORE (chemin du .jks), HERMES_KEYSTORE_PASSWORD, HERMES_KEY_ALIAS, HERMES_KEY_PASSWORD.
 * Sans clé, le release est signé avec la clé de debug de la machine (mises à jour impossibles
 * entre APK compilés sur des machines différentes).
 */
val signing: Map<String, String> = run {
    val file = rootProject.file("keystore.properties")
    val props = Properties().apply { if (file.exists()) file.inputStream().use { load(it) } }
    listOf("HERMES_KEYSTORE", "HERMES_KEYSTORE_PASSWORD", "HERMES_KEY_ALIAS", "HERMES_KEY_PASSWORD")
        .mapNotNull { k -> (System.getenv(k)?.takeIf { it.isNotBlank() } ?: props.getProperty(k))?.let { k to it } }.toMap()
}
val releaseKey = signing.size == 4 && file(signing.getValue("HERMES_KEYSTORE")).exists()
if (!releaseKey) logger.warn("⚠️ Pas de clé de signature release : APK signé avec la clé de debug.")

android {
    namespace = "com.alcabat.hermesconnector"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.alcabat.hermesconnector"
        minSdk = 26
        targetSdk = 37
        versionCode = 36
        versionName = appVersion
    }

    signingConfigs {
        if (releaseKey) create("release") {
            storeFile = file(signing.getValue("HERMES_KEYSTORE"))
            storePassword = signing.getValue("HERMES_KEYSTORE_PASSWORD")
            keyAlias = signing.getValue("HERMES_KEY_ALIAS")
            keyPassword = signing.getValue("HERMES_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName(if (releaseKey) "release" else "debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }
}

android {
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    // Widgets d'écran d'accueil
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    // Glance tire WorkManager 2.7.1 (+ Room 2.2) : trop ancien pour targetSdk 37 → plantage au démarrage.
    implementation("androidx.work:work-runtime-ktx:2.11.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Tunnel WireGuard embarqué (userspace, wireguard-go)
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    // Rendu des écrans hors appareil (captures de contrôle, test ignoré sans SCREENSHOTS=1)
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}
