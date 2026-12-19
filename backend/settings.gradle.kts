// Gradle settings for the Micro-Stocking Network backend (modular monolith).
// Each business module is its own Gradle project; see docs/decisions/0001-modular-monolith.md.

rootProject.name = "microstock-backend"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include(
    "shared", // Module 0: money, IDs, errors, outbox, idempotency, audit, settings, auth
    "identity", // Module 1 (skeleton in step 1: stockist profiles + seed)
    "catalogue", // Module 2 (skeleton in step 1: brands, SKUs + seed)
    "inventory", // Module 3 (step 3: stock ledger, inbound, reservations, counts)
    "dispatch", // Module 5 (skeleton in step 1: cities, areas + seed)
    "app", // Entry point: wires every module
)
