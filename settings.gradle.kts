pluginManagement {
    repositories {
        google()
        mavenCentral() // <-- CORREGIDO
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()

        // Repositorio de la librería youtubedl-android (JitPack)
        maven { url = uri("https://jitpack.io") }

        // Repositorio de FFmpegKit
        maven { url = uri("https://repo.ffmpegkit.com/maven") }
    }
}

rootProject.name = "MusicDownloaderApp"
include(":app")