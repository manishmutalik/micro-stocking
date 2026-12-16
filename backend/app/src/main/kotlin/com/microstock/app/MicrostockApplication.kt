// Backend entry point: starts the modular monolith with every module on the classpath.

package com.microstock.app

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

/** Scans every module under `com.microstock`, so a module joins the app by being a dependency of `app`. */
@SpringBootApplication(scanBasePackages = ["com.microstock"])
class MicrostockApplication

/** Starts the backend. */
fun main(args: Array<String>) {
    runApplication<MicrostockApplication>(*args)
}
