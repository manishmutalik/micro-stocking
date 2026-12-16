# identity (module 1: identity and access)

**Purpose:** who someone is and what they may do: OTP login, brand users, staff single sign-on and
stockist verification.

**Status:** skeleton from build step 1. It owns one table and seeds three stockists. The rest of the
module (OTP, SSO, documents, verification, `GET /me`, events, IDN-01 to IDN-05) is built in step 2.

## Data it owns (so far)

| Table | What |
| --- | --- |
| `stockist_profiles` | Name, phone, address, map location (PostGIS point), area ID, status |

## Seed data

Three fictional, `APPROVED` stockists inside the Baner area (`PunePilotSeed.STOCKIST_1..3`). They
are approved without documents because the documents table arrives in step 2 (IDN-02 applies to all
real stockists).

## Public API, events, rules

None yet (step 2).

## Tests

Covered by `backend/app` integration tests (`FoundationsIT`) until the module has its own logic.
