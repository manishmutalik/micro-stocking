// Module inventory (module 3): the stock ledger, inbound notes and receiving, reservations, counts,
// transfers and return requests. Talks to other modules only through their `api` packages
// (identity: which stockists may hold stock; catalogue: SKUs and brands).

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":identity"))
    implementation(project(":catalogue"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("net.jqwik:jqwik:1.9.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
