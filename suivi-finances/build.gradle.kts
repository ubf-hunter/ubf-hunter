// Les plugins Kotlin sont chargés une seule fois ici (sans les appliquer), puis réutilisés par :core et :app.
plugins {
    id("org.jetbrains.kotlin.jvm") apply false
    id("org.jetbrains.kotlin.plugin.serialization") apply false
}
