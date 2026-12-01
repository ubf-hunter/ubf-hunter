pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version "2.0.21"
        id("org.jetbrains.kotlin.android") version "2.0.21"
        id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21"
        id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
        id("com.android.application") version "8.7.3"
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "suivi-finances"

include(":core")

// Le module Android a besoin du dépôt Maven de Google : on ne l'inclut qu'en CI
// ou quand on le demande explicitement (-PwithApp).
if (System.getenv("CI") != null || providers.gradleProperty("withApp").isPresent) {
    include(":app")
}
