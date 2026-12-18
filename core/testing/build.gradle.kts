plugins {
    alias(libs.plugins.pdfreader.jvm.library)
}

dependencies {
    api(project(":core:common"))
}
