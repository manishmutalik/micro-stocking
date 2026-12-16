# 0013. How people sign in, and how modules share places

- Status: Accepted
- Date: 2026-12-16
- Rules: IDN-01, IDN-03, IDN-05, BRP-01

## Context

The handover gives phone OTP to customers and stockists and SSO to staff, but doesn't say how brand
users sign in. IDN-01 asks for a per-phone rate limit without a number. Identity and catalogue both
need to know which city and area a map point is in, but cities and areas belong to dispatch, and
dispatch (step 5) will depend on identity, so a direct dependency would be a cycle.

## Decision

- **Brand users sign in with phone OTP** (purpose `BRAND`), the same flow as stockists. A phone belongs
  to at most one active brand; the token carries that `brand_id`. After signing up a brand, the portal
  calls `POST /auth/refresh` to get a token with the new brand in it.
- **OTP rate limit:** `otp.maxRequestsPerHour` starts at **5** per phone per hour. This is our
  starting value, not the handover's; it is a Business setting, so ops can change it. Tracked in
  `docs/open-decisions.md`.
- **Staff:** Google Workspace and Microsoft Entra ID tokens are checked against the providers' keys,
  and the verified email must be an active `staff_users` row. In the `local` and `test` profiles only, a
  `DEV` provider accepts any staff email so the ops console works without real SSO credentials, and
  the OTP response echoes the code. Both switches are off by default.
- **Shared geography ports:** `shared.api.geo` defines `AreaLocator` and `CityDirectory`; dispatch
  implements them. Identity and catalogue use the ports, so no business module depends on dispatch.
- **Public endpoints:** each module declares the paths it serves without a token as a
  `PublicEndpoints` bean; the app's security configuration collects them instead of listing paths.

## Consequences

- Brand teams don't need email or passwords; inviting a teammate is adding their phone.
- Before real SMS (step 6), codes are only logged (`LoggingOtpSender`), so production sign-in waits
  for an SMS provider.
- Dispatch's step 5 work can depend on identity without a cycle.
