// Minimal Spring Boot app used only by the shared module's integration tests.

package com.microstock.shared.integration

import org.springframework.boot.autoconfigure.SpringBootApplication

/** Boots only the shared module's beans. */
@SpringBootApplication(scanBasePackages = ["com.microstock.shared"])
class SharedTestApplication
