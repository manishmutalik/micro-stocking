// Module delivery (module 6): carriers, bookings, carrier webhooks, proof of delivery and failed
// deliveries. One CarrierAdapter per carrier; the rest of the system never calls a carrier directly.
// Talks to other modules only through their `api` packages (dispatch: trips; inventory: photo checks).

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":dispatch"))
    implementation(project(":inventory"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
