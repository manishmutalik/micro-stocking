-- Settings for OTP login (IDN-01), added in build step 2 with the identity module.
-- validMinutes and maxAttempts are the values written in IDN-01 ("valid for 5 minutes, at most 5
-- attempts"). IDN-01 asks for a per-phone rate limit without a number: 5 requests an hour is a
-- starting value chosen in step 2 (see docs/decisions/0013-identity-sign-in.md); ops can change it.

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('otp.validMinutes',      NULL, '5', 'seed:handover'), -- IDN-01: valid for 5 minutes
    ('otp.maxAttempts',       NULL, '5', 'seed:handover'), -- IDN-01: at most 5 attempts
    ('otp.maxRequestsPerHour', NULL, '5', 'seed:step-2')   -- IDN-01: rate limit per phone number
ON CONFLICT DO NOTHING;
