// Module dispatch (module 5): cities and areas, stockist availability, assignments (which stockist
// packs each order), pick lists, delivery slots and trips. Talks to other modules only through their
// `api` packages (identity: approved stockists; inventory: availability, holds and picking).

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":identity"))
    implementation(project(":inventory"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("net.jqwik:jqwik:1.9.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
