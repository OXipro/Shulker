dependencies {
    api(project(":packages:shulker-cluster-api"))
    api(project(":packages:shulker-cluster-api-redis"))

    // Agones
    api(project(":packages:google-agones-sdk"))

    // Kubernetes / fabric8 is compile-only here so server agents do not
    // shade the client. Proxy agent redeclares it as a runtime dependency.
    compileOnlyApi(libs.kubernetes.client.api)
    compileOnly(libs.kubernetes.client)
    compileOnly(libs.kubernetes.client.http)
}
