plugins {
    alias(libs.plugins.pdfreader.android.library)
    alias(libs.plugins.pdfreader.android.hilt)
}

android {
    namespace = "com.pdfreader.core.datastore"
}

dependencies {
    implementation(project(":core:common"))
    implementation(libs.androidx.datastore.preferences)
}
