# Stockist app (Module 13)

The only mobile app. Stockists use it to receive stock, pack orders, hand them to carrier riders
and see their earnings.

**Status:** `apply` (K7, step 2), `home`, `receive` (K2) and `count` are built (step 3). `pack` and
`handover` arrive in step 5.

**Stack:** React Native with Expo, TypeScript (strict), expo-camera for QR scanning, expo-sqlite for the
offline store. A small screen stack in `App.tsx` stands in for Expo Router until step 5 (ADR 0015).

## Layout

One folder per feature under `features/` (screens, hooks and API calls together):

| Folder              | What                                                                |
| ------------------- | ------------------------------------------------------------------- |
| `features/home/`    | Today: deliveries to receive, stock count, upload status            |
| `features/receive/` | Receive stock (K2): scan carton QR codes, check expiry, shelf photo |
| `features/count/`   | Blind stock count, one item at a time (INV-08)                      |
| `features/sync/`    | Offline store, cached deliveries and counts, upload queue (STK-01)  |
| `features/stock/`   | Words for these screens in English, Hindi and Marathi               |
| `features/apply/`   | Phone OTP, application form, five-document checklist, status (K7)   |
| `theme.ts`          | Design system values for React Native                               |

## Run

```bash
pnpm --filter @microstock/stockist-app dev       # Expo web on http://localhost:8081
pnpm --filter @microstock/stockist-app android   # Android device or emulator
```

Set `EXPO_PUBLIC_BACKEND_URL` when the backend is not on `http://localhost:8080` (on a phone, use
your computer's LAN address). The backend's `local` profile allows the Expo web origin
(`http://localhost:8081`) through CORS; native builds don't need it.

## Apply (design K7)

1. Language chips (English, हिंदी, मराठी) at the top of every screen (STK-02). The choice is sent as
   the applicant's preferred language.
2. Phone OTP. In local development the backend echoes the code and the screen shows it.
3. Name, home address, where the stock will be kept, and the phone's location. The backend picks the
   delivery area from the location and refuses addresses outside every open area.
4. The checklist: five rows with a status pill and a progress bar. Tapping a row opens the camera
   (the photo library on web). The photo is encrypted by the backend (IDN-04). Rejected documents show
   the reason and can be photographed again. FSSAI shows "We'll help" because ops can register for the
   applicant and upload it.
5. Once ops approve all five checks and activate the stockist (IDN-02), the app says so and continues
   to home.

The token is kept in the phone's secure storage. Hindi and Marathi wording needs a native speaker's check
(`TODO(review)` in `strings.ts`).

## Receive stock (design K2)

1. Home shows deliveries waiting. Open one from the brand.
2. Point the camera at each carton's QR label, or type the code. Each carton appears with its product,
   units and best-before date. A carton expiring too soon (INV-02) shows "Don't accept" straight away.
3. Tap a carton to correct units, damaged units, batch or expiry.
4. Take a photo of the stock on the shelf (INV-01), then Finish. Cartons not scanned are marked missing.

## Stock count

One product batch per screen with big − and + buttons. The expected number is never shown (INV-08).

## Offline (STK-01)

Everything is saved on the phone first (SQLite; `localStorage` on web) and uploaded by a queue that
retries after 5 s, 15 s, 1 min and 5 min, with an `Idempotency-Key` so a retry never counts twice. Home
shows "N items waiting to upload" and a "Try again now" button. Deliveries and the open count are cached,
so the app works without internet.
