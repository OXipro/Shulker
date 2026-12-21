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
    relocate("redis.clients.jedis", "shulker.jedis")
}
