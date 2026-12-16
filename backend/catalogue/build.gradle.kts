// Module catalogue (module 2): brands, verification, plans, SKUs, images, Storefront settings and
// brand themes. Talks to other modules only through their `api` packages (identity: brand admins).

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":identity"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("net.jqwik:jqwik:1.9.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
