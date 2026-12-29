java {
    disableAutoTargetJvm()
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.17.1-R0.1-SNAPSHOT")
    implementation(project(":signs-shared"))
    compileOnly("com.aelion.aero:aero-api:${property("aeroApiVersion")}")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(16)
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching(listOf("plugin.yml", "aero-module.json")) {
        expand(props)
    }
}

tasks.jar {
    dependsOn(configurations.runtimeClasspath)
    dependsOn(":signs-shared:jar")
    dependsOn(":common:jar")
    archiveFileName.set("aelion-signs-paper-1_17-${project.version}.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }
    })
}
