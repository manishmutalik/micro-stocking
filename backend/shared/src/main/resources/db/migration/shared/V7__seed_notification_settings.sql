-- Settings for notifications (module 8), added in build step 6. The handover asks for queued sends
-- with retries (NTF-04) but names no numbers; these are my starting values, editable by ops and listed
-- in docs/open-decisions.md.
-- notifications.maxAttempts: tries per channel before a message is marked failed (a WhatsApp failure
--   falls back to SMS at once, NTF-02, and the SMS gets its own tries).
-- notifications.retryMinutes: wait before the next try; it grows with each try (1x, 2x, 3x ...).

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('notifications.maxAttempts',  NULL, '3', 'seed:step-6'), -- NTF-04: tries per channel
    ('notifications.retryMinutes', NULL, '2', 'seed:step-6')  -- NTF-04: minutes before a retry, times the try number
ON CONFLICT DO NOTHING;
