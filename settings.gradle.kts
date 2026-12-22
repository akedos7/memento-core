// Yalnız bu reponun kendi derlemesi için. Uygulamalar modülleri kendi settings.gradle.kts dosyasından bağlar (README).
pluginManagement {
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

rootProject.name = "memento-core"
include(":memento-protokol", ":memento-android")
project(":memento-protokol").projectDir = file("protokol")
project(":memento-android").projectDir = file("android")
