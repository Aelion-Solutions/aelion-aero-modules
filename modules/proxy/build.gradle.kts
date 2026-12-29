// Aero module: the shared part only uses the module API, one class per proxy type does the rest.
java {
    // The Velocity API needs a JDK 25 to compile against, but BungeeCord also runs on Java 21.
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

    testImplementation("com.aelion.aero:aero-module-api:${property("aeroModuleApiVersion")}")
    testImplementation(platform("org.junit:junit-bom:5.14.5"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("aero-module.json") {
        expand(props)
    }
}

tasks.jar {
    archiveFileName.set("aelion-proxy-${project.version}.jar")
}

tasks.test {
    useJUnitPlatform()
}
