plugins {
    alias(libs.plugins.pdfreader.android.compose)
    alias(libs.plugins.pdfreader.android.hilt)
}

android {
    namespace = "com.pdfreader.feature.tts"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:media"))
    implementation(project(":core:design-system"))
    implementation(project(":core:filesystem"))
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.core.ktx)
    testImplementation(project(":core:testing"))
}
