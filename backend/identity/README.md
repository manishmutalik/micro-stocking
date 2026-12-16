# identity (module 1: identity and access)

**Purpose:** who someone is and what they may do: phone OTP sign-in for customers, stockists and
brand users, single sign-on for staff, brand teams, and stockist applications and verification.

**Status:** built in step 2.

## Data it owns

| Table | What |
| --- | --- |
| `users` | One row per phone number (canonical `+91` form) that has signed in |
| `roles` | The five roles and their permission lists |
| `otp_challenges` | OTP codes (hashed), attempts, expiry, purpose |
| `sessions` | Issued tokens (for audit and refresh) |
| `staff_users` | Ops and admin staff by work email; **no password column** (IDN-05) |
| `brand_users` | People who work for a brand, with their brand role; one active brand per phone |
| `stockist_profiles` | Name, phone, address, PostGIS location, area, storage point, language, status, reason |
| `stockist_documents` | One encrypted document per check, with review status and reason |

## REST API

| Endpoint | Who | Does |
| --- | --- | --- |
| `POST /api/v1/auth/otp/request` | anyone | Sends an OTP for a purpose (`CUSTOMER`, `STOCKIST`, `BRAND`); rate-limited per phone |
| `POST /api/v1/auth/otp/verify` | anyone | Checks the code and returns a token scoped to the user's brand or stockist profile |
| `POST /api/v1/auth/staff/sso` | staff | Exchanges a Google Workspace or Microsoft Entra ID token for a staff token |
| `POST /api/v1/auth/refresh` | phone users | New token with fresh scope (e.g. after a brand sign-up); staff sign in again instead |
| `GET /api/v1/me` | signed in | Who am I: roles, brand, stockist |
| `POST /api/v1/brand-users/invite`, `GET /api/v1/brand-users` | brand admin, ops | Brand team |
| `POST`, `GET /api/v1/stockists/applications` | applicant / ops | Apply; ops list the review queue |
| `GET /api/v1/stockists/{id}` | the stockist, ops | Application with the five checks |
| `PUT`, `GET /api/v1/stockists/{id}/documents/{check}` | the stockist (upload), ops | Upload or view one document; every view is audited |
| `PATCH /api/v1/stockists/{id}/verification` | ops | Approve or reject one check, or approve, reject, suspend or reactivate the stockist; needs a reason (OPS-01) |

In the `local` and `test` profiles the OTP response echoes the code (`identity.otp.dev-echo`) and a
`DEV` single sign-on provider accepts any staff email (`identity.sso.dev-enabled`). Both are off in
the default profile.

## Public Kotlin API (`com.microstock.identity.api`)

`IdentityApi`: `stockist(id)`, `isStockistAssignable(id)` (IDN-02, for dispatch in step 5) and
`addBrandAdmin(...)` (used by catalogue when a brand signs up).

## Events

Published: `StockistApproved`, `StockistSuspended`, `StockistReactivated`, `BrandUserAdded`.
Consumed: none.

## Rules implemented

- **IDN-01** a code lives `otp.validMinutes` (5) and allows `otp.maxAttempts` (5) tries; wrong tries
  are saved even though the request fails. Requests per phone per hour are capped by
  `otp.maxRequestsPerHour` (see ADR 0013 for the starting value).
- **IDN-02** a stockist is `APPROVED` only once all five checks (ID, address, police verification,
  society NOC, FSSAI registration) are approved; `isStockistAssignable` re-checks the documents too.
- **IDN-03** brand users reach only their brand, stockists only their own profile; others get 404.
- **IDN-04** documents are encrypted with AES-256-GCM (`DocumentCipher`, shared) and every view is
  written to the audit log with who, what and when.
- **IDN-05** staff tokens come only from SSO; `staff_users` has no password.

## Seed data

Three `APPROVED` stockists in Baner with five approved sample documents each; one applicant,
Kavita Deshmukh (+91 98000 00011), with five documents waiting for review; brand admins for each
seed brand (+91 98100 00001 to 03, and +91 98100 00011 for the pending brand Millet Mornings); staff
`ops@microstock.example` (ops) and `admin@microstock.example` (admin).

## Tests

Unit: `OtpChallengeTest`, `PhoneNumberTest`, `StockistVerificationTest`, `OidcStaffIdentityVerifierTest`.
Integration (in `backend/app`): `SignInIT`, `StockistVerificationIT`, `MilestoneStep2IT`.
