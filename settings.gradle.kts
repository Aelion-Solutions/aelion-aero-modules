pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

fun loadDotEnv(file: File): Map<String, String> {
    if (!file.isFile) return emptyMap()
    val out = linkedMapOf<String, String>()
    file.forEachLine { raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) return@forEachLine
        val idx = line.indexOf('=')
        if (idx <= 0) return@forEachLine
        val key = line.substring(0, idx).trim()
        var value = line.substring(idx + 1).trim()
        if ((value.startsWith("\"") && value.endsWith("\""))
            || (value.startsWith("'") && value.endsWith("'"))
        ) {
            value = value.substring(1, value.length - 1)
        }
        out[key] = value
    }
    return out
}

val dotenv = loadDotEnv(settingsDir.resolve(".env"))

fun envOrDot(name: String, fallback: String = ""): String {
    val fromEnv = System.getenv(name)?.trim().orEmpty()
    if (fromEnv.isNotEmpty()) return fromEnv
    return dotenv[name]?.trim().orEmpty().ifEmpty { fallback }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        mavenLocal()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
        maven {
            name = "AelionMaven"
            url = uri("https://maven.aelion.solutions/releases")
        }
        val gprToken = envOrDot("GITHUB_TOKEN")
        if (gprToken.isNotEmpty()) {
            maven {
                name = "GitHubPackagesAero"
                url = uri("https://maven.pkg.github.com/Aelion-Solutions/aelion-aero")
                credentials {
                    username = envOrDot("GITHUB_ACTOR", "token")
                    password = gprToken
                }
            }
        }
    }
}

rootProject.name = "aelion-aero-modules"

fun module(name: String, path: String) {
    include(name)
    project(":$name").projectDir = file(path)
}

module("common", "common")
module("luckperms", "modules/luckperms")
module("party", "modules/party")
module("proxy", "modules/proxy")
module("signs-shared", "modules/signs/shared")
module("signs-bukkit-1_8", "modules/signs/bukkit-1_8")
module("signs-bukkit-1_13", "modules/signs/bukkit-1_13")
module("signs-paper-1_17", "modules/signs/paper-1_17")
module("signs-paper-1_21", "modules/signs/paper-1_21")
module("signs-paper-26", "modules/signs/paper-26")
