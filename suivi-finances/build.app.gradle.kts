// Version complète (CI ou -PwithApp) : tous les plugins sont chargés une seule fois à la racine,
// pour que le plugin Kotlin et le plugin Android partagent le même chargeur de classes.
plugins {
    id("org.jetbrains.kotlin.jvm") apply false
    id("org.jetbrains.kotlin.android") apply false
    id("org.jetbrains.kotlin.plugin.serialization") apply false
    id("org.jetbrains.kotlin.plugin.compose") apply false
    id("com.android.application") apply false
}
