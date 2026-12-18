plugins {
    alias(libs.plugins.pdfreader.android.library)
    alias(libs.plugins.pdfreader.android.hilt)
}

android {
    namespace = "com.pdfreader.core.pdfengine"
}

dependencies {
    implementation(project(":core:common"))
    implementation(libs.pdfium.android)
    implementation(libs.pdfbox.android)
    implementation(libs.androidx.core.ktx)
}
