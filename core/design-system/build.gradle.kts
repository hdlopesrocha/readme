plugins {
    alias(libs.plugins.pdfreader.android.compose)
}

android {
    namespace = "com.pdfreader.core.designsystem"
}

dependencies {
    implementation(project(":core:common"))
}
