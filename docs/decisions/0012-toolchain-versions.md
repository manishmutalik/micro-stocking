# 0012. Toolchain versions chosen in step 1

- Status: Accepted
- Date: 2026-12-16

| Area       | Choice                                                      | Why                                                                               |
| ---------- | ----------------------------------------------------------- | --------------------------------------------------------------------------------- |
| JVM        | Java 21 (Temurin)                                           | Current LTS supported by Spring Boot 4                                            |
| Backend    | Spring Boot 4.1, Kotlin 2.3, Gradle 8.14                    | Current supported Spring Boot line; Kotlin version from its BOM                   |
| JSON       | Jackson 3 (Spring Boot 4 default)                           | Comes with Spring Boot 4                                                          |
| SQL        | `JdbcClient` + Flyway 12                                    | Explicit SQL is easy to read and review; no ORM magic in the ledger-style modules |
| Lint       | ktlint (Gradle plugin 15), detekt 2.0 alpha                 | detekt 1.x does not support Kotlin 2.3; move to 2.0 final when released           |
| API docs   | springdoc-openapi 3                                         | Spring Boot 4 support                                                             |
| Tests      | JUnit 5, jqwik (property tests), Testcontainers 2, ArchUnit | Handover asks for Testcontainers and property-based tests                         |
| Node       | Node 22 LTS, pnpm 10, Turborepo                             | Node 22 runs TypeScript directly, used by the fake servers                        |
| TypeScript | 6.0 (not 7.0)                                               | typescript-eslint supports up to 6.0                                              |
| Web        | Next.js 16 (App Router), React 19, Tailwind CSS 4           | Handover stack; Tailwind 4 takes design tokens as CSS variables                   |
| Mobile     | Expo SDK 58, React Native 0.89                              | Handover stack (Android first)                                                    |

Upgrade by changing the version in one place (`backend/build.gradle.kts`, the package's
`package.json`) and adding a new record if the choice itself changes.
