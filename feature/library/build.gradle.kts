plugins {
    alias(libs.plugins.pdfreader.android.compose)
    alias(libs.plugins.pdfreader.android.hilt)
}

android {
    namespace = "com.pdfreader.feature.library"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:pdf-engine"))
    implementation(project(":core:filesystem"))
    implementation(project(":core:design-system"))
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.documentfile)
    testImplementation(project(":core:testing"))
}
