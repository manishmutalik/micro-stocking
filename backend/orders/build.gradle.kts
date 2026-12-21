// Module orders (module 4): Storefront carts and delivery quotes, checkout, orders and their life
// cycle, customers per brand, the tracking page. Talks to other modules only through their `api`
// packages (catalogue: brands, SKUs, delivery-fee policy; inventory: availability and reservations; dispatch: who packs each order).

plugins {
    `java-library`
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":identity"))
    implementation(project(":catalogue"))
    implementation(project(":inventory"))
    implementation(project(":payments"))
    implementation(project(":dispatch"))
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("net.jqwik:jqwik:1.9.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
