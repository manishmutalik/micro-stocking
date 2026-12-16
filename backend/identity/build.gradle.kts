// Module identity (module 1): OTP sign-in, staff SSO, brand users and stockist verification.
// Talks to other modules only through their `api` packages and the shared ports.

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("com.nimbusds:nimbus-jose-jwt")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
