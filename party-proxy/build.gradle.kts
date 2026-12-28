// Aero module: runs on every proxy, so it only uses the shared module API.
dependencies {
    compileOnly("com.aelion.aero:aero-module-api:${property("aeroModuleApiVersion")}")

    testImplementation("com.aelion.aero:aero-module-api:${property("aeroModuleApiVersion")}")
    testImplementation(platform("org.junit:junit-bom:5.14.5"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("aero-module.json") {
        expand(props)
    }
}

tasks.jar {
    archiveFileName.set("aelion-party-${project.version}.jar")
}

tasks.test {
    useJUnitPlatform()
}
