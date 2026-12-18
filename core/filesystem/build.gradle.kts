plugins {
    alias(libs.plugins.pdfreader.android.library)
    alias(libs.plugins.pdfreader.android.hilt)
}

android {
    namespace = "com.pdfreader.core.filesystem"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:pdf-engine"))
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.core.ktx)
}
