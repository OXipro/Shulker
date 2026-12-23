plugins {
    alias(libs.plugins.buildconfig)
}

dependencies {
    // Shulker
    commonImplementation(project(":packages:shulker-proxy-api"))
    commonImplementation(project(":packages:shulker-cluster-api-impl"))
    commonImplementation("com.oxipro.optimalchoice:oc-api:1.0")
    commonImplementation("com.oxipro.optimalchoice:oc-core:1.0")
    commonImplementation("com.oxipro.optimalchoice:oc-redis:1.0")

    // Kubernetes watches (server directory, drain, LB address)
    commonImplementation(libs.kubernetes.client) {
        exclude(group = "io.fabric8", module = "kubernetes-httpclient-vertx")
    }
    commonImplementation(libs.kubernetes.client.http)

    // Utils
    commonImplementation(libs.apache.commons.io)
    commonImplementation(libs.snakeyaml)
    commonImplementation(libs.guava)
}

tasks.withType<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>().configureEach {
    relocate("com.google.protobuf", "shulker.protobuf")
    relocate("com.google.api", "shulker.google.api")
    relocate("com.google.rpc", "shulker.google.rpc")
    relocate("com.google.common", "shulker.google.common")
    relocate("com.google.thirdparty", "shulker.google.thirdparty")
    relocate("com.google.gson", "shulker.google.gson")
    relocate("redis.clients.jedis", "shulker.jedis")
    relocate("redis.clients.authentication", "shulker.jedis.authentication")
    relocate("org.yaml.snakeyaml", "shulker.snakeyaml")
    relocate("org.apache.commons.pool2", "shulker.pool2")
    relocate("org.apache.commons.io", "shulker.commons.io")
    relocate("org.json", "shulker.json")
    relocate("org.slf4j", "shulker.slf4j")
    relocate("net.byteflux.libby", "shulker.libby")
    relocate("io.perfmark", "shulker.perfmark")
    relocate("io.fabric8", "shulker.fabric8")
    relocate("com.fasterxml.jackson", "shulker.jackson")
    relocate("okhttp3", "shulker.okhttp3")
    relocate("okio", "shulker.okio")
    relocate("kotlin", "shulker.kotlin")
    relocate("kotlinx", "shulker.kotlinx")
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("velocityJar") {
    dependencies {
        exclude(dependency("com.oxipro.optimalchoice:oc-api:.*"))
        exclude(dependency("net.kyori:.*:.*"))
    }
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("bungeecordJar") {
    relocate("net.kyori", "shulker.kyori")
}

tasks.named("processBungeecordResources", ProcessResources::class.java) {
    inputs.property("version", project.version)
    expand("version" to project.version)
}

ktlint {
    filter {
        exclude {
            it.file.path.contains(layout.buildDirectory.dir("generated").get().toString())
        }
    }
}

buildConfig {
    packageName("io.shulkermc.proxy")

    sourceSets.getByName("velocity") {
        buildConfigField("String", "VERSION", "\"${project.version}\"")
    }
}
