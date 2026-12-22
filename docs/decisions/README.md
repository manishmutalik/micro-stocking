# Decision records

Short records of important design choices (handover coding standards: "Record important design
choices as short decision records in `docs/decisions/`"). One file per decision, numbered in order.
A decision is changed by adding a new record that supersedes the old one, never by rewriting history.

| #                                                    | Decision                                                                | Status   |
| ---------------------------------------------------- | ----------------------------------------------------------------------- | -------- |
| [0001](0001-modular-monolith.md)                     | One Spring Boot app made of Gradle modules                              | Accepted |
| [0002](0002-transactional-outbox.md)                 | Transactional outbox with an in-process relay                           | Accepted |
| [0003](0003-money-in-paise.md)                       | Money as integer paise, percentages as basis points, half-up rounding   | Accepted |
| [0004](0004-typed-ids.md)                            | Typed IDs as Kotlin value classes over UUIDv7                           | Accepted |
| [0005](0005-jwt-auth-and-roles.md)                   | HMAC-signed JWTs, five roles, admin implies ops                         | Accepted |
| [0006](0006-error-model.md)                          | One error body for every API                                            | Accepted |
| [0007](0007-idempotency.md)                          | Idempotency keys claimed in their own transaction                       | Accepted |
| [0008](0008-migrations-per-module.md)                | Flyway per module with its own history table                            | Accepted |
| [0009](0009-city-id-everywhere.md)                   | `city_id` on every table, enforced by a test                            | Accepted |
| [0010](0010-early-module-skeletons-for-seed-data.md) | Seed data lives in the module that owns it, so step 1 adds skeletons    | Accepted |
| [0011](0011-design-tokens.md)                        | Design tokens come from the Stitch design system file                   | Accepted |
| [0012](0012-toolchain-versions.md)                   | Toolchain versions chosen in step 1                                     | Accepted |
| [0013](0013-identity-sign-in.md)                     | Brand users sign in with OTP; shared geography ports                    | Accepted |
| [0014](0014-documents-and-images.md)                 | Documents encrypted in Postgres; images behind object storage           | Accepted |
| [0015](0015-inventory-ledger-and-stockist-app.md)    | Inventory ledger with a trigger; offline-first stockist app             | Accepted |
| [0016](0016-dispatch-and-delivery.md)                | Dispatch and delivery: stockist chosen at checkout, carrier booking     | Accepted |
| [0017](0017-notifications.md)                        | Notifications: one queue, WhatsApp then SMS, fake providers for now     | Accepted |
| [0018](0018-shopify-integration.md)                  | Shopify: thin app, logic in the backend, fake Shopify until a store     | Accepted |
| [0019](0019-money-ledger-and-billing.md)             | Money: one ledger, weekly statements, switches for the open tax choices | Accepted |

Template: copy [`template.md`](template.md).
