plugins {
    `kotlin-dsl`
}

group = "com.pdfreader.buildlogic"

dependencies {
    implementation(libs.android.gradle.plugin)
    implementation(libs.kotlin.gradle.plugin)
    // Applied by id only; kept off the compile classpath because their Kotlin metadata
    // is newer than the Kotlin compiler embedded in Gradle 8.10's kotlin-dsl.
    runtimeOnly(libs.ksp.gradle.plugin)
    runtimeOnly(libs.compose.gradle.plugin)
    runtimeOnly(libs.hilt.android.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "pdfreader.android.library"
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidCompose") {
            id = "pdfreader.android.compose"
            implementationClass = "AndroidComposeConventionPlugin"
        }
        register("androidApplication") {
            id = "pdfreader.android.application"
            implementationClass = "AndroidApplicationConventionPlugin"
        }
        register("androidHilt") {
            id = "pdfreader.android.hilt"
            implementationClass = "AndroidHiltConventionPlugin"
        }
        register("jvmLibrary") {
            id = "pdfreader.jvm.library"
            implementationClass = "JvmLibraryConventionPlugin"
        }
    }
}
