plugins {
    alias(libs.plugins.pdfreader.android.library)
    alias(libs.plugins.pdfreader.android.hilt)
}

android {
    namespace = "com.pdfreader.feature.documentstructure"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:pdf-engine"))
    testImplementation(project(":core:testing"))
}
