# 0005. HMAC-signed JWTs, five roles, admin implies ops

- Status: Accepted
- Date: 2026-12-16
- Rules: IDN-03, IDN-05, OPS-02

## Decision

- The backend issues and verifies its own JWTs (HS256) with `JwtTokenService`. The key comes from
  `MICROSTOCK_AUTH_JWT_SECRET` (at least 32 bytes); the app refuses to start without it.
- Claims: `sub` (user ID), `roles` (`customer`, `stockist`, `brand_user`, `ops`, `admin`), and the
  scope used for row-level filters (IDN-03): `city_id`, `brand_id`, `stockist_id`.
- Spring Security maps roles to `ROLE_*` authorities; endpoints use `@PreAuthorize("hasRole('OPS')")`.
- **Admin implies ops** through a role hierarchy. OPS-02 says ops run daily operations and only admins
  may additionally change settings, run payouts or approve large write-offs, so an admin is a
  superset of ops.
- Identity (module 1) will issue tokens after OTP login and staff SSO (IDN-05: no staff passwords).
  Until then, `POST /dev/tokens` mints tokens for any role, only when
  `microstock.dev.token-endpoint-enabled=true` (the `local` profile).

## Consequences

- Stateless: no session store. Token revocation (for example on stockist suspension) will need a
  short token lifetime plus a deny list in Redis; decide when identity is built.
- Moving to asymmetric keys (RS256) later only changes `JwtTokenService`.
