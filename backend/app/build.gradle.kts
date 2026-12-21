// The backend entry point: one Spring Boot application that wires every module, security and config.

plugins {
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":identity"))
    implementation(project(":catalogue"))
    implementation(project(":inventory"))
    implementation(project(":orders"))
    implementation(project(":payments"))
    implementation(project(":dispatch"))
    implementation(project(":delivery"))
    implementation(project(":notifications"))
    implementation(project(":integration-shopify"))
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.3.0")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("com.redis:testcontainers-redis")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The OpenAPI spec is exported by OpenApiExportTest into the api-client package.
tasks.named<Test>("test") {
    systemProperty("openapi.output", rootProject.file("../packages/api-client/openapi.json").absolutePath)
}

// One runnable jar named app.jar (used by the Dockerfile); no plain jar.
tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") { archiveFileName.set("app.jar") }
tasks.named<Jar>("jar") { enabled = false }
