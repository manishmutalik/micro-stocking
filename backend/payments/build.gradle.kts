// Module payments (module 7), build step 4 part: collecting customer payments and refunds through a
// PaymentGateway (a demo gateway until a real one is connected). Step 8: the money ledger, brand
// statements and plan billing, stockist earnings and payouts. Orders depends on payments, so payments
// reads order money through the OrderBillingSource port that orders implements.

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":identity"))
    implementation(project(":catalogue"))
    implementation(project(":inventory"))
    implementation(project(":dispatch"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("net.jqwik:jqwik:1.9.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
