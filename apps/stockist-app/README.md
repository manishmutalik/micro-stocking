# Stockist app (Module 13)

The only mobile app. Stockists use it to receive stock, pack orders, hand them to carrier riders
and see their earnings.

**Status:** build step 1 shell. It starts (Android, iOS or web), uses the design system's stockist
sizes (18px body, 56px touch targets, STK-02) and shows whether the backend is reachable. The
`apply`, `receive` and `count` screens arrive in step 3, `pack` and `handover` in step 5.

**Stack:** React Native with Expo, TypeScript (strict). Expo Router, TanStack Query, an offline
store, the camera scanner and notifications are added with the first real screens.

## Layout

One folder per feature under `features/` (screens, hooks and API calls together):

| Folder           | What                                  |
| ---------------- | ------------------------------------- |
| `features/home/` | Home screen shell                     |
| `theme.ts`       | Design system values for React Native |

## Run

```bash
pnpm --filter @microstock/stockist-app dev       # Expo web on http://localhost:8081
pnpm --filter @microstock/stockist-app android   # Android device or emulator
```

Set `EXPO_PUBLIC_BACKEND_URL` when the backend is not on `http://localhost:8080` (on a phone, use
your computer's LAN address).
