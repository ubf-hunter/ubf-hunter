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

// Le module Android a besoin du dépôt Maven de Google : on ne l'inclut qu'en CI
// ou quand on le demande explicitement (-PwithApp).
val withApp = System.getenv("CI") != null || providers.gradleProperty("withApp").isPresent
rootProject.buildFileName = if (withApp) "build.app.gradle.kts" else "build.core.gradle.kts"

include(":core")
if (withApp) include(":app")
