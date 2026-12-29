// Aero module: one JAR for servers and proxies, so everything is Java 8 bytecode.
java {
    // The Velocity API needs a JDK 25 to compile against.
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
    disableAutoTargetJvm()
}

dependencies {
    compileOnly("com.aelion.aero:aero-module-api-velocity:${property("aeroModuleApiVersion")}")
    compileOnly("com.aelion.aero:aero-module-api-bungee:${property("aeroModuleApiVersion")}")
    compileOnly("com.velocitypowered:velocity-api:4.4.1")
    compileOnly("net.md-5:bungeecord-api:1.21-R0.3") {
        exclude(group = "com.mojang")
    }
    // The classes come from the LuckPerms plugin, see needsPlugins in aero-module.json.
    compileOnly("net.luckperms:api:5.4")

    testImplementation("com.aelion.aero:aero-module-api:${property("aeroModuleApiVersion")}")
    testImplementation("net.luckperms:api:5.4")
    testImplementation(platform("org.junit:junit-bom:5.14.5"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.compileJava {
    options.release.set(8)
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("aero-module.json") {
        expand(props)
    }
}

tasks.jar {
    archiveFileName.set("aelion-luckperms-${project.version}.jar")
}

tasks.test {
    useJUnitPlatform()
}
