# Stockist app (Module 13)

The only mobile app. Stockists use it to receive stock, pack orders, hand them to carrier riders
and see their earnings.

**Status:** the `apply` feature (design K7) is built, brought forward from step 3 so a stockist can
be approved end to end in step 2. `receive` and `count` arrive in step 3, `pack` and `handover` in
step 5. The home screen is still the step 1 shell.

**Stack:** React Native with Expo, TypeScript (strict). Expo Router, TanStack Query, an offline
store, the camera scanner and notifications are added with the first real screens.

## Layout

One folder per feature under `features/` (screens, hooks and API calls together):

| Folder            | What                                                              |
| ----------------- | ----------------------------------------------------------------- |
| `features/home/`  | Home screen shell                                                 |
| `features/apply/` | Phone OTP, application form, five-document checklist, status (K7) |
| `theme.ts`        | Design system values for React Native                             |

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

The token is kept in the phone's secure storage. Offline queuing of uploads (STK-01) comes with the
offline store in step 3. Hindi and Marathi wording needs a native speaker's check
(`TODO(review)` in `strings.ts`).
