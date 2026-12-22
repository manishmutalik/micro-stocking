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
    "orders", // Module 4 (step 4: carts, quotes, checkout, orders, tracking)
    "payments", // Module 7 (step 4: payment collection and refunds; step 8: ledger, statements, stockist earnings, payouts)
    "dispatch", // Module 5 (step 5: availability, assignments, pick lists, slots, trips, areas)
    "delivery", // Module 6 (step 5: carrier adapters, fake carrier, manual booking, webhooks)
    "notifications", // Module 8 (step 6: templates, queue, WhatsApp/SMS/email channels, preferences)
    "integration-shopify", // Module 9 (step 7: Shopify connections, SKU map, order import, stock and tracking back)
    "app", // Entry point: wires every module
)
