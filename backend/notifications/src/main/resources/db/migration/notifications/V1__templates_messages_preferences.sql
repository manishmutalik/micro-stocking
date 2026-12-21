-- Module 8 (notifications), build step 6: message templates, every message sent (with its outcome)
-- and people's channel preferences. Recipients' IDs from other modules are kept without foreign keys
-- (ADR 0001). See notifications/README.md and docs/decisions/0017-notifications.md.

-- Templates per message, channel and language (NTF-03: English, Hindi, Marathi). channel NULL means
-- "any phone channel" (WhatsApp and SMS share the text); a channel-specific row wins over it. city_id
-- NULL is the network-wide text; a city's own row wins over it.
-- TODO(decision: WhatsApp and SMS providers): provider_template_id holds the approved WhatsApp template
-- name or the DLT-registered SMS template ID once providers are chosen.
CREATE TABLE notification_templates (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    city_id              uuid,
    template_key         text        NOT NULL,
    channel              text CHECK (channel IN ('WHATSAPP', 'SMS', 'PUSH', 'EMAIL')),
    language             text        NOT NULL CHECK (language IN ('en', 'hi', 'mr')),
    subject              text,
    body                 text        NOT NULL,
    small_print          text,
    provider_template_id text,
    active               boolean     NOT NULL DEFAULT true,
    updated_at           timestamptz NOT NULL DEFAULT now(),
    updated_by           text        NOT NULL DEFAULT 'seed:step-6'
);
CREATE UNIQUE INDEX notification_templates_one_per_slot ON notification_templates (
    template_key, COALESCE(channel, '*'), language, COALESCE(city_id, '00000000-0000-0000-0000-000000000000'::uuid));

-- Every message, one row per channel tried (NTF-02: a WhatsApp failure adds an SMS row pointing back at
-- it through fallback_of). The handler that reacts to an event only adds QUEUED rows; the sender job
-- sends them and retries (NTF-04), so a failing provider never blocks the order flow. fallback_channel is
-- the next channel in the recipient's chain at queue time (SMS after WhatsApp, unless they turned SMS off).
CREATE TABLE notifications (
    id                  uuid PRIMARY KEY,
    city_id             uuid,
    dedupe_key          text        NOT NULL UNIQUE,
    event_id            uuid,
    event_type          text,
    template_key        text        NOT NULL,
    audience            text        NOT NULL CHECK (audience IN ('CUSTOMER', 'BRAND', 'STOCKIST', 'OPS', 'USER')),
    recipient_type      text        NOT NULL,
    recipient_id        text        NOT NULL,
    recipient_label     text        NOT NULL,
    address             text        NOT NULL,
    channel             text        NOT NULL CHECK (channel IN ('WHATSAPP', 'SMS', 'PUSH', 'EMAIL')),
    language            text        NOT NULL,
    sender_name         text        NOT NULL,
    subject             text,
    body                text        NOT NULL,
    small_print         text,
    variables           jsonb       NOT NULL DEFAULT '{}'::jsonb,
    order_id            uuid,
    brand_id            uuid,
    status              text        NOT NULL CHECK (status IN ('QUEUED', 'SENT', 'FAILED', 'SKIPPED')),
    attempts            int         NOT NULL DEFAULT 0,
    next_attempt_at     timestamptz,
    provider            text,
    provider_message_id text,
    last_error          text,
    fallback_channel    text CHECK (fallback_channel IN ('SMS')),
    fallback_of         uuid REFERENCES notifications (id),
    created_at          timestamptz NOT NULL DEFAULT now(),
    sent_at             timestamptz,
    updated_at          timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX notifications_due_idx ON notifications (next_attempt_at) WHERE status = 'QUEUED';
CREATE INDEX notifications_order_idx ON notifications (order_id) WHERE order_id IS NOT NULL;
CREATE INDEX notifications_recent_idx ON notifications (created_at DESC);

-- What a brand team member or a stockist wants: which phone channels, and (brand users) the language.
-- NTF-03: a stockist's language comes from their profile (identity), not from here.
CREATE TABLE notification_preferences (
    id               uuid PRIMARY KEY,
    city_id          uuid,
    recipient_type   text        NOT NULL CHECK (recipient_type IN ('BRAND_USER', 'STOCKIST')),
    recipient_id     text        NOT NULL,
    whatsapp_enabled boolean     NOT NULL DEFAULT true,
    sms_enabled      boolean     NOT NULL DEFAULT true,
    language         text CHECK (language IN ('en', 'hi', 'mr')),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    UNIQUE (recipient_type, recipient_id)
);

-- Seed templates. Customer messages start with the brand's name and carry the network's name only in
-- small print (NTF-01). The Hindi and Marathi texts still need a native speaker's check
-- (docs/open-decisions.md). Ops alerts are emails in English.
INSERT INTO notification_templates (template_key, channel, language, subject, body, small_print) VALUES
    ('order_paid.customer', NULL, 'en', NULL, '{{brandName}}: thank you for your order {{orderCode}} ({{total}}). It arrives {{slotLabel}}. Track it here: {{trackingUrl}}', 'Delivered by Micro Stockist'),
    ('order_paid.customer', NULL, 'hi', NULL, '{{brandName}}: आपके ऑर्डर {{orderCode}} ({{total}}) के लिए धन्यवाद। यह {{slotLabel}} पहुँचेगा। यहाँ ट्रैक करें: {{trackingUrl}}', 'डिलीवरी: Micro Stockist'),
    ('order_paid.customer', NULL, 'mr', NULL, '{{brandName}}: तुमच्या ऑर्डर {{orderCode}} ({{total}}) बद्दल धन्यवाद. ती {{slotLabel}} पोहोचेल. इथे ट्रॅक करा: {{trackingUrl}}', 'डिलिव्हरी: Micro Stockist'),
    ('out_for_delivery.customer', NULL, 'en', NULL, '{{brandName}}: your order {{orderCode}} is on its way. Track it or get help here: {{trackingUrl}}', 'Delivered by Micro Stockist'),
    ('out_for_delivery.customer', NULL, 'hi', NULL, '{{brandName}}: आपका ऑर्डर {{orderCode}} रास्ते में है। ट्रैक करें या मदद लें: {{trackingUrl}}', 'डिलीवरी: Micro Stockist'),
    ('out_for_delivery.customer', NULL, 'mr', NULL, '{{brandName}}: तुमची ऑर्डर {{orderCode}} वाटेवर आहे. ट्रॅक करा किंवा मदत घ्या: {{trackingUrl}}', 'डिलिव्हरी: Micro Stockist'),
    ('delivery_failed.customer', NULL, 'en', NULL, '{{brandName}}: we couldn''t deliver your order {{orderCode}}. See what happens next and tell us what suits you: {{trackingUrl}}', 'Delivered by Micro Stockist'),
    ('delivery_failed.customer', NULL, 'hi', NULL, '{{brandName}}: आपका ऑर्डर {{orderCode}} डिलीवर नहीं हो सका। आगे क्या होगा, यहाँ देखें और हमें बताएं: {{trackingUrl}}', 'डिलीवरी: Micro Stockist'),
    ('delivery_failed.customer', NULL, 'mr', NULL, '{{brandName}}: तुमची ऑर्डर {{orderCode}} पोहोचवता आली नाही. पुढे काय होईल ते इथे पाहा आणि आम्हाला कळवा: {{trackingUrl}}', 'डिलिव्हरी: Micro Stockist'),
    ('assignment_failed.customer', NULL, 'en', NULL, '{{brandName}}: your order {{orderCode}} may be a little late. We''re on it and will keep you posted: {{trackingUrl}}', 'Delivered by Micro Stockist'),
    ('assignment_failed.customer', NULL, 'hi', NULL, '{{brandName}}: आपके ऑर्डर {{orderCode}} में थोड़ी देर हो सकती है। हम इस पर काम कर रहे हैं और आपको बताते रहेंगे: {{trackingUrl}}', 'डिलीवरी: Micro Stockist'),
    ('assignment_failed.customer', NULL, 'mr', NULL, '{{brandName}}: तुमच्या ऑर्डर {{orderCode}} ला थोडा उशीर होऊ शकतो. आम्ही लक्ष देत आहोत आणि तुम्हाला कळवत राहू: {{trackingUrl}}', 'डिलिव्हरी: Micro Stockist'),
    ('order_paid.brand', NULL, 'en', NULL, 'New order {{orderCode}}: {{itemCount}} items, {{total}}, delivery {{slotLabel}}. Orders: {{portalUrl}}', NULL),
    ('order_paid.brand', NULL, 'hi', NULL, 'नया ऑर्डर {{orderCode}}: {{itemCount}} आइटम, {{total}}, डिलीवरी {{slotLabel}}। ऑर्डर: {{portalUrl}}', NULL),
    ('order_paid.brand', NULL, 'mr', NULL, 'नवीन ऑर्डर {{orderCode}}: {{itemCount}} वस्तू, {{total}}, डिलिव्हरी {{slotLabel}}. ऑर्डर: {{portalUrl}}', NULL),
    ('delivery_failed.brand', NULL, 'en', NULL, 'Delivery failed for order {{orderCode}}: {{cause}}. Our ops team is handling it.', NULL),
    ('delivery_failed.brand', NULL, 'hi', NULL, 'ऑर्डर {{orderCode}} की डिलीवरी नहीं हो सकी: {{cause}}। हमारी ऑप्स टीम इसे देख रही है।', NULL),
    ('delivery_failed.brand', NULL, 'mr', NULL, 'ऑर्डर {{orderCode}} ची डिलिव्हरी होऊ शकली नाही: {{cause}}. आमची ऑप्स टीम हे पाहत आहे.', NULL),
    ('low_stock.brand', NULL, 'en', NULL, 'Restock alert: {{skuName}} is down to {{units}} units in {{areaName}} (alert level {{threshold}}). Send stock: {{portalUrl}}', NULL),
    ('low_stock.brand', NULL, 'hi', NULL, 'स्टॉक कम: {{areaName}} में {{skuName}} के केवल {{units}} यूनिट बचे हैं (अलर्ट स्तर {{threshold}})। स्टॉक भेजें: {{portalUrl}}', NULL),
    ('low_stock.brand', NULL, 'mr', NULL, 'स्टॉक कमी: {{areaName}} मध्ये {{skuName}} चे फक्त {{units}} युनिट उरले आहेत (अलर्ट पातळी {{threshold}}). स्टॉक पाठवा: {{portalUrl}}', NULL),
    ('batch_near_expiry.brand', NULL, 'en', NULL, 'Pull-back needed: {{skuName}} batch {{batchNumber}} ({{units}} units) expires on {{expiryDate}} and can no longer be sold. Plan a pickup: {{portalUrl}}', NULL),
    ('batch_near_expiry.brand', NULL, 'hi', NULL, 'वापसी ज़रूरी: {{skuName}} बैच {{batchNumber}} ({{units}} यूनिट) {{expiryDate}} को एक्सपायर होगा और अब बेचा नहीं जा सकता। पिकअप तय करें: {{portalUrl}}', NULL),
    ('batch_near_expiry.brand', NULL, 'mr', NULL, 'परत घेणे आवश्यक: {{skuName}} बॅच {{batchNumber}} ({{units}} युनिट) {{expiryDate}} ला एक्सपायर होईल आणि आता विकता येणार नाही. पिकअप ठरवा: {{portalUrl}}', NULL),
    ('statement_issued.brand', NULL, 'en', NULL, 'Your statement for {{period}} is ready: {{amount}}. See it in the brand portal: {{portalUrl}}', NULL),
    ('statement_issued.brand', NULL, 'hi', NULL, '{{period}} का आपका स्टेटमेंट तैयार है: {{amount}}। ब्रांड पोर्टल में देखें: {{portalUrl}}', NULL),
    ('statement_issued.brand', NULL, 'mr', NULL, '{{period}} चे तुमचे स्टेटमेंट तयार आहे: {{amount}}. ब्रँड पोर्टलमध्ये पाहा: {{portalUrl}}', NULL),
    ('stockist_assigned.stockist', NULL, 'en', NULL, 'New pick request: order {{orderCode}}, {{units}} items. Pack by {{packBy}}. Open the app to start.', NULL),
    ('stockist_assigned.stockist', NULL, 'hi', NULL, 'नया पिक अनुरोध: ऑर्डर {{orderCode}}, {{units}} आइटम। {{packBy}} तक पैक करें। शुरू करने के लिए ऐप खोलें।', NULL),
    ('stockist_assigned.stockist', NULL, 'mr', NULL, 'नवीन पिक विनंती: ऑर्डर {{orderCode}}, {{units}} वस्तू. {{packBy}} पर्यंत पॅक करा. सुरू करण्यासाठी ॲप उघडा.', NULL),
    ('batch_near_expiry.stockist', NULL, 'en', NULL, 'Please set aside {{skuName}} batch {{batchNumber}} ({{units}} units): it is too close to expiry to sell. The brand will collect it.', NULL),
    ('batch_near_expiry.stockist', NULL, 'hi', NULL, 'कृपया {{skuName}} बैच {{batchNumber}} ({{units}} यूनिट) अलग रखें: इसकी एक्सपायरी बहुत पास है, इसे बेचा नहीं जा सकता। ब्रांड इसे ले जाएगा।', NULL),
    ('batch_near_expiry.stockist', NULL, 'mr', NULL, 'कृपया {{skuName}} बॅच {{batchNumber}} ({{units}} युनिट) बाजूला ठेवा: त्याची एक्सपायरी खूप जवळ आहे, ते विकता येणार नाही. ब्रँड ते घेऊन जाईल.', NULL),
    ('pack_deadline_missed.stockist', NULL, 'en', NULL, 'Reminder: order {{orderCode}} was due to be packed by {{packBy}}. It has been passed on so the customer isn''t kept waiting. Please keep your availability up to date in the app.', NULL),
    ('pack_deadline_missed.stockist', NULL, 'hi', NULL, 'याद दिलाना: ऑर्डर {{orderCode}} {{packBy}} तक पैक होना था। ग्राहक को इंतज़ार न करना पड़े, इसलिए इसे आगे भेज दिया गया है। कृपया ऐप में अपनी उपलब्धता अपडेट रखें।', NULL),
    ('pack_deadline_missed.stockist', NULL, 'mr', NULL, 'आठवण: ऑर्डर {{orderCode}} {{packBy}} पर्यंत पॅक व्हायला हवी होती. ग्राहकाला थांबावे लागू नये म्हणून ती पुढे दिली आहे. कृपया ॲपमध्ये तुमची उपलब्धता अद्ययावत ठेवा.', NULL),
    ('payout_sent.stockist', NULL, 'en', NULL, 'Your earnings for {{period}}, {{amount}}, have been sent to your bank account.', NULL),
    ('payout_sent.stockist', NULL, 'hi', NULL, '{{period}} की आपकी कमाई, {{amount}}, आपके बैंक खाते में भेज दी गई है।', NULL),
    ('payout_sent.stockist', NULL, 'mr', NULL, '{{period}} ची तुमची कमाई, {{amount}}, तुमच्या बँक खात्यात पाठवली आहे.', NULL),
    ('otp.user', NULL, 'en', NULL, '{{code}} is your sign-in code. It expires in {{minutes}} minutes. Do not share it with anyone.', NULL),
    ('otp.user', NULL, 'hi', NULL, '{{code}} आपका साइन-इन कोड है। यह {{minutes}} मिनट में समाप्त हो जाएगा। इसे किसी के साथ साझा न करें।', NULL),
    ('otp.user', NULL, 'mr', NULL, '{{code}} हा तुमचा साइन-इन कोड आहे. तो {{minutes}} मिनिटांत संपेल. तो कोणालाही सांगू नका.', NULL),
    ('delivery_failed.ops', 'EMAIL', 'en', 'Delivery failed: {{orderCode}} ({{brandName}})', 'The delivery of order {{orderCode}} for {{brandName}} failed: {{cause}}. Who pays: {{payer}}.

Open the exceptions inbox: {{opsUrl}}', NULL),
    ('low_stock.ops', 'EMAIL', 'en', 'Rebalance hint: {{skuName}} in {{areaName}}', '{{brandName}}''s {{skuName}} is down to {{units}} sellable units in {{areaName}} (alert level {{threshold}}). Check whether another stockist in the city holds spare units before the brand''s next inbound.

Ops console: {{opsUrl}}', NULL),
    ('batch_near_expiry.ops', 'EMAIL', 'en', 'Near expiry: {{skuName}} batch {{batchNumber}}', 'Batch {{batchNumber}} of {{brandName}}''s {{skuName}} ({{units}} units at {{stockistName}}) expires on {{expiryDate}} and can no longer be picked (INV-07). The brand and the stockist have been told.

Ops console: {{opsUrl}}', NULL),
    ('assignment_failed.ops', 'EMAIL', 'en', 'Order needs a stockist: {{orderCode}} ({{brandName}})', 'Nobody could be assigned to pack order {{orderCode}} for {{brandName}}: {{reason}}.

Pick a stockist or cancel and refund from the exceptions inbox: {{opsUrl}}', NULL);
