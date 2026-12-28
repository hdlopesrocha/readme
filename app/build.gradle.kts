import java.util.Properties

plugins {
    alias(libs.plugins.pdfreader.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing credentials live outside version control (keystore.properties + keystore/).
// The signed release binaries are staged in releases/ so CI never needs the signing key.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.pdfreader.app"

    defaultConfig {
        applicationId = "com.pdfreader.app"
        versionCode = 8
        versionName = "1.1.0"
        ndk {
            // Ship every ABI Android 8.0+ devices and emulators use (32/64-bit ARM and x86)
            // so the release APK installs on any device or AVD.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
            // Sign with the JAR scheme as well as v2 and v3 so installers and verification
            // tools that only understand v1 (or require v3) accept the APK too.
            isV1SigningEnabled = true
            isV2SigningEnabled = true
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    packaging {
        jniLibs {
            // Compress the four-ABI native libraries inside the APK and extract them on
            // install. This keeps the committed release APK well under GitHub's 100 MB
            // per-file limit while supporting every ABI.
            useLegacyPackaging = true
        }
    }

    sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("core/database/schemas"))
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:filesystem"))
    implementation(project(":core:pdf-engine"))
    implementation(project(":core:design-system"))
    implementation(project(":core:media"))
    implementation(project(":feature:library"))
    implementation(project(":feature:viewer"))
    implementation(project(":feature:tts"))
    implementation(project(":feature:document-structure"))
    implementation(project(":feature:ocr"))
    implementation(project(":feature:search"))
    implementation(project(":feature:annotations"))
    implementation(project(":feature:bookmarks"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:spatial"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.mlkit.text.recognition)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.sqlite.bundled)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(project(":core:pdf-engine"))
    androidTestImplementation(project(":core:database"))
    androidTestImplementation(project(":core:filesystem"))
}
