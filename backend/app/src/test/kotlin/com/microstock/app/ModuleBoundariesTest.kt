// Architecture rules from the handover's coding standards, checked on every build.

package com.microstock.app

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.Test

class ModuleBoundariesTest {
    private val classes =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .importPackages("com.microstock")

    private val businessModules =
        listOf("identity", "catalogue", "inventory", "orders", "payments", "dispatch", "delivery", "notifications", "shopify")

    @Test
    fun `a module uses another module only through its api package`() {
        businessModules.forEach { module ->
            val others = businessModules - module
            others.forEach { other ->
                noClasses()
                    .that()
                    .resideInAPackage("com.microstock.$module..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                        "com.microstock.$other.domain..",
                        "com.microstock.$other.application..",
                        "com.microstock.$other.infrastructure..",
                        "com.microstock.$other.web..",
                    ).allowEmptyShould(true)
                    .check(classes)
            }
        }
    }

    @Test
    fun `business modules use only the shared module's api package`() {
        noClasses()
            .that()
            .resideInAnyPackage(*businessModules.map { "com.microstock.$it.." }.toTypedArray())
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                "com.microstock.shared.application..",
                "com.microstock.shared.infrastructure..",
                "com.microstock.shared.domain..",
            ).check(classes)
    }

    @Test
    fun `the shared module never depends on a business module`() {
        noClasses()
            .that()
            .resideInAPackage("com.microstock.shared..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(*businessModules.map { "com.microstock.$it.." }.toTypedArray())
            .check(classes)
    }
}
