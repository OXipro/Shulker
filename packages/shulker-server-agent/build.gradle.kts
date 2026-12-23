import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

dependencies {
    commonApi(project(":packages:shulker-server-api"))
    commonApi(project(":packages:shulker-cluster-api-impl"))
    commonImplementation("com.oxipro.optimalchoice:oc-api:1.0")
    commonImplementation("com.oxipro.optimalchoice:oc-core:1.0")
    commonImplementation("com.oxipro.optimalchoice:oc-redis:1.0")
    commonImplementation(libs.snakeyaml)

    // Agones
    commonImplementation(project(":packages:google-agones-sdk"))
}

setOf("processPaperResources").forEach { taskName ->
    tasks.named(taskName, ProcessResources::class.java) {
        inputs.property("version", project.version)
        expand("version" to project.version)
    }
}

tasks.withType(ShadowJar::class.java) {
    relocate("com.google.protobuf", "shulker.protobuf")
    relocate("com.google.api", "shulker.google.api")
    relocate("com.google.rpc", "shulker.google.rpc")
    relocate("com.google.common", "shulker.google.common")
    relocate("com.google.thirdparty", "shulker.google.thirdparty")
    relocate("redis.clients.jedis", "shulker.jedis")
    relocate("redis.clients.authentication", "shulker.jedis.authentication")
    relocate("org.yaml.snakeyaml", "shulker.snakeyaml")
    relocate("org.apache.commons.pool2", "shulker.pool2")
    relocate("org.json", "shulker.json")
    relocate("net.byteflux.libby", "shulker.libby")
    relocate("io.perfmark", "shulker.perfmark")
    relocate("kotlin", "shulker.kotlin")
    relocate("kotlinx", "shulker.kotlinx")
}

tasks.named<ShadowJar>("paperJar") {
    manifest {
        attributes["paperweight-mappings-namespace"] = "mojang"
    }

    dependencies {
        exclude(dependency("net.kyori:.*:.*"))
        exclude(dependency("com.google.code.gson:gson:.*"))
        exclude(dependency("org.slf4j:slf4j-api:.*"))
    }
}

tasks.named<ShadowJar>("minestomJar") {
    relocate("com.google.gson", "shulker.google.gson")
    relocate("org.slf4j", "shulker.slf4j")
    relocate("net.kyori", "shulker.kyori")
}
