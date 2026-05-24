// Top-level build file where you can add configuration options common to all sub-projects/modules.
import java.util.Properties

plugins {
    id("com.android.application") version "9.0.1" apply false
    id("com.android.library") version "9.0.1" apply false
    id("com.google.gms.google-services") version "4.4.4" apply false
}

fun loadEverlimeConfig(): Properties {
    val merged = Properties()
    listOf("config/client.properties", "config/private.properties").forEach { rel ->
        val f = file(rel)
        if (f.exists()) f.inputStream().use { merged.load(it) }
    }
    return merged
}

val everlimeConfig = loadEverlimeConfig()

subprojects {
    everlimeConfig.forEach { (key, value) ->
        val name = key.toString()
        if (name.startsWith("org.gradle.") || name == "android.useAndroidX" || name == "android.nonTransitiveRClass") {
            return@forEach
        }
        if (value.toString().isNotBlank()) {
            extensions.extraProperties.set(name, value.toString())
        }
    }
}

