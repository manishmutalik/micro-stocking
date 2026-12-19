// Module payments (module 7), build step 4 part: collecting customer payments and refunds through a
// PaymentGateway (a demo gateway until the payment-collector decision is made). Statements, plan
// billing and payouts arrive in step 8. Depends only on shared: other modules call its api package.

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("net.jqwik:jqwik:1.9.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
