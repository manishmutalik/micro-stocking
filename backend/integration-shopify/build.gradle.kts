// Module integration-shopify (module 9, backend side): stores Shopify connections, maps Shopify variants to
// SKUs, turns Shopify orders into network orders and writes stock and tracking back. The Shopify-facing app
// (install, webhooks, delivery rates, settings screen) is apps/shopify-app. Talks to other modules only
// through their `api` packages.

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":catalogue"))
    implementation(project(":inventory"))
    implementation(project(":orders"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
