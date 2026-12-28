pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PdfReader"

include(
    ":app",
    ":core:common",
    ":core:database",
    ":core:datastore",
    ":core:filesystem",
    ":core:pdf-engine",
    ":core:design-system",
    ":core:media",
    ":core:testing",
    ":feature:library",
    ":feature:viewer",
    ":feature:tts",
    ":feature:document-structure",
    ":feature:ocr",
    ":feature:search",
    ":feature:annotations",
    ":feature:bookmarks",
    ":feature:settings",
    ":feature:spatial",
)
