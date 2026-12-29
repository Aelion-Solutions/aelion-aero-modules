plugins {
    `java-library`
}

// aero-api is published with Java 21 toolchain metadata but bytecode release 8.
java {
    disableAutoTargetJvm()
}

dependencies {
    compileOnly("org.spigotmc:spigot-api:1.8.8-R0.1-SNAPSHOT")
    api(project(":plugins-common"))
    compileOnly("com.aelion.aero:aero-api:${property("aeroApiVersion")}")
    // Without aero-api of the same version: as a plugin, Signs must keep running on older Aero.
    listOf("aero-module-api", "aero-module-api-bukkit").forEach { name ->
        val moduleApi = "com.aelion.aero:$name:${property("aeroModuleApiVersion")}"
        compileOnlyApi(moduleApi) { isTransitive = false }
        testImplementation(moduleApi) { isTransitive = false }
    }

    testImplementation("org.spigotmc:spigot-api:1.8.8-R0.1-SNAPSHOT")
    testImplementation("com.aelion.aero:aero-api:${property("aeroApiVersion")}")
    testImplementation(platform("org.junit:junit-bom:5.14.5"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
}

tasks.test {
    useJUnitPlatform()
}
