// Module notifications (module 8): every message (WhatsApp, SMS, push, email) is sent from here,
// in the brand's name for customer messages. Other modules publish events; this module decides who to
// tell and how. Talks to other modules only through their `api` packages.

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":identity"))
    implementation(project(":catalogue"))
    implementation(project(":orders"))
    implementation(project(":dispatch"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
