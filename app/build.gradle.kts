import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing lives outside the repository: the keystore and its
// credentials are never committed or shipped with the APK.
val signingPropsFile = file(
    System.getenv("ASPIL_SIGNING_PROPERTIES")
        ?: "${System.getProperty("user.home")}/.config/a-simple-island/signing.properties"
)
val signingProps = Properties().apply {
    if (signingPropsFile.isFile) signingPropsFile.inputStream().use { load(it) }
}

android {
    namespace = "com.liquidcrystal.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aspil"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "4.9.1-beta"
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        resourceConfigurations += listOf("en", "es")
    }

    signingConfigs {
        create("release") {
            // Null when the protected properties file is absent: the release
            // build then fails loudly instead of silently using another key.
            storeFile = signingProps.getProperty("storeFile")?.let { file(it) }
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
            // minSdk 26 never needs v1; v2+v3 cover every supported release.
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = false
        }
    }

    buildTypes {
        debug {
            // Independently installable next to the Release build.
            applicationIdSuffix = ".debug"
        }
        release {
            isDebuggable = false
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")
    implementation("androidx.palette:palette:1.0.0")
    testImplementation("junit:junit:4.13.2")
}
