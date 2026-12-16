/**
 * Stockist app theme. React Native can't use the web Tailwind theme, so it reads the same
 * colour and size values from the design system (docs/design/design-system.md): 18px body text and
 * 56px touch targets for the stockist app (STK-02: large buttons, few words).
 */
export const theme = {
  color: {
    surface: "#FAF7F2",
    card: "#FFFFFF",
    outline: "#ECE7DF",
    text: "#2B2A33",
    textMuted: "#6E6C78",
    primary: "#C9BEF2",
    onPrimary: "#2E2466",
    primaryTint: "#EEEAFB",
    surfaceLow: "#F5F1EA",
    outlineVariant: "#D9D2C7",
    butterTint: "#FBF4DC",
    onButter: "#6B5413",
    sageTint: "#E4F0E7",
    onSage: "#2F5B3E",
    roseTint: "#FBE8EC",
    onRose: "#8E2F44",
  },
  size: {
    body: 18,
    bodyLineHeight: 26,
    title: 22,
    touchTarget: 56,
    radiusCard: 16,
    radiusButton: 14,
    pad: 20,
  },
} as const;
