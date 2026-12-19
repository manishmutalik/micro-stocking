# Open decisions

The handover lists choices the code must not guess. Each is built so it can be switched by setting
or interface, marked `TODO(decision: ...)` in code, and waits for an answer.

| Decision                                                                                 | How the code waits                                                                                                 | Status                       |
| ---------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ | ---------------------------- |
| Who collects Storefront payments (network account or each brand's own) (PAY-07)          | `PaymentGateway` interface with both modes behind a setting (step 4); the fake gateway is generic                  | Open                         |
| GST treatment as a possible e-commerce operator                                          | Tax lines as separate ledger accounts, no tax logic hard-coded (step 4/8)                                          | Open                         |
| Final prices for plans, fees and stockist pay                                            | Seeded starting values in `settings`; never in code                                                                | Open (seeded values in use)  |
| Auto-reship value limit (ORD-07)                                                         | `support.autoReshipLimit` seeded **unset**; auto-reship off while unset                                            | Open                         |
| Write-off approval limit (OPS-02)                                                        | `ops.writeOffApprovalLimit` seeded **unset**; every write-off needs admin approval while unset                     | Open                         |
| Which carriers grant API access, and when (DLV-05)                                       | Manual booking recorded through the adapter; fake carrier for development                                          | Open                         |
| Shopify app listing: public or custom per brand                                          | Built as a public app; installation method decided later                                                           | Open                         |
| Starting value for `dispatch.planLeadMinutes` (DSP-04)                                   | Named in DSP-04 without a value; seeded **unset**. Needed before step 5                                            | **New question from step 1** |
| Can a brand move from Fulfil back to Storefront? (CAT-05 only names Storefront → Fulfil) | Refused with a clear message; `TODO(decision)` in `PlanChanges`                                                    | **New question from step 2** |
| Approved font list for brand themes (CAT-06)                                             | Four fonts with Devanagari fallback: Plus Jakarta Sans, Fraunces, Lora, DM Sans; `TODO(confirm)` in `ApprovedFont` | **New question from step 2** |
| OTP request limit per phone (IDN-01 names a limit, not a number)                         | `otp.maxRequestsPerHour` seeded at 5 (ADR 0013); a Business setting                                                | **New question from step 2** |
| SMS provider for OTPs                                                                    | Codes are only logged until step 6 adds the SMS sender                                                             | Open (step 6)                |
| Which SSO provider the ops team uses (IDN-05 names Google Workspace or Microsoft Entra)  | Backend accepts both when configured; the ops console shows Google's button when `GOOGLE_CLIENT_ID` is set         | **New question from step 2** |
| Low-stock alert threshold (brand portal "Low", `LowStock` event)                         | `inventory.lowStockUnits` = 10 per area, a Business setting ops can change                                         | Decided (Manish, 2026-12-19) |
| Shelf life needed at receiving (INV-02) vs the 12-month product rule (CAT-01)            | Separate setting `shelfLife.minMonthsAtReceiving` = 3; CAT-01 keeps `shelfLife.minMonthsAtInbound` = 12            | Decided (Manish, 2026-12-19) |
| How the stock count accuracy score is measured (INV-08)                                  | Unit-based: 1 − units off ÷ units expected (ADR 0015)                                                              | Decided (Manish, 2026-12-19) |
