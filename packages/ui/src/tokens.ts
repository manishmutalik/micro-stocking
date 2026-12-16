/**
 * Design tokens of the Micro-Stocking Network design system.
 *
 * Source of truth: docs/design/design-system.md (copied from the Stitch storefront design zip,
 * `micro_stocking_network_design_system.md`) and the status colour map in the design brief.
 * `theme.css` is generated from this file by `pnpm --filter @microstock/ui generate:theme`;
 * a test fails if the two drift apart.
 *
 * Module: packages/ui. Related rules: STF-06 (status colours stay the same for every brand),
 * CAT-07 (text on any colour reaches 4.5:1 contrast).
 */

/** Colour tokens. Each pastel hue has a tint (backgrounds, pills), a fill and an `on-` (text) tone. */
export const colors = {
  primary: "#C9BEF2",
  "on-primary": "#2E2466",
  "primary-tint": "#EEEAFB",
  surface: "#FAF7F2",
  "on-surface": "#2B2A33",
  "surface-container-lowest": "#FFFFFF",
  "surface-container-low": "#F5F1EA",
  "surface-container": "#EFEAE1",
  "on-surface-variant": "#6E6C78",
  outline: "#ECE7DF",
  "outline-variant": "#D9D2C7",
  sage: "#B5D3BD",
  "on-sage": "#2F5B3E",
  "sage-tint": "#E4F0E7",
  peach: "#F5C6AE",
  "on-peach": "#8A3F1F",
  "peach-tint": "#FCEDE4",
  butter: "#F2DE9B",
  "on-butter": "#6B5413",
  "butter-tint": "#FBF4DC",
  sky: "#B9D3EE",
  "on-sky": "#25507A",
  "sky-tint": "#E6F0FA",
  rose: "#F0B9C4",
  "on-rose": "#8E2F44",
  "rose-tint": "#FBE8EC",
} as const;

/** Name of a colour token. */
export type ColorToken = keyof typeof colors;

/** The pastel hues that have tint, fill and text tones. */
export const hues = ["primary", "sage", "peach", "butter", "sky", "rose"] as const;

/** One of the six pastel hues. */
export type Hue = (typeof hues)[number];

/** A text style: font size, weight, line height and letter spacing in px. */
export interface TypeStyle {
  readonly fontSize: number;
  readonly fontWeight: number;
  readonly lineHeight: number;
  readonly letterSpacing?: number;
}

/** Font families: Plus Jakarta Sans for Latin text, Noto Sans Devanagari for Hindi and Marathi. */
export const fontFamily = {
  sans: '"Plus Jakarta Sans", "Noto Sans Devanagari", system-ui, sans-serif',
} as const;

/** Type scale. `body-stockist` is the larger body text used in the stockist app. */
export const typography = {
  display: { fontSize: 28, fontWeight: 700, lineHeight: 34, letterSpacing: -0.3 },
  title: { fontSize: 22, fontWeight: 700, lineHeight: 28, letterSpacing: -0.2 },
  heading: { fontSize: 18, fontWeight: 600, lineHeight: 24 },
  body: { fontSize: 16, fontWeight: 400, lineHeight: 24 },
  "body-stockist": { fontSize: 18, fontWeight: 400, lineHeight: 26 },
  small: { fontSize: 14, fontWeight: 500, lineHeight: 20 },
  caption: { fontSize: 12, fontWeight: 500, lineHeight: 16 },
} as const satisfies Record<string, TypeStyle>;

/** Spacing on an 8-point grid, in px. */
export const spacing = {
  "gutter-xs": 4,
  "gutter-sm": 8,
  "gutter-md": 12,
  "gutter-lg": 16,
  "card-pad": 20,
  "gutter-xl": 24,
  "desktop-pad": 32,
  section: 40,
} as const;

/** Corner radii in px; `full` is a pill. */
export const radius = {
  sm: 8,
  DEFAULT: 14,
  button: 14,
  card: 16,
  full: 9999,
} as const;

/** Control heights in px: 52 on web, 56 in the stockist app. */
export const controlHeight = {
  web: 52,
  stockist: 56,
} as const;

/** The only shadow allowed: a whisper on elevated sheets and sticky checkout bars. */
export const elevation = {
  whisper: "0 1px 2px rgba(43, 42, 51, 0.06)",
} as const;

/** Motion: quiet and fast. */
export const motion = {
  "state-change": { duration: "120ms", easing: "ease-out" },
  "sheet-enter": { duration: "240ms", easing: "cubic-bezier(0.2, 0, 0, 1)" },
  "sheet-exit": { duration: "160ms", easing: "cubic-bezier(0.3, 0, 1, 1)" },
} as const;

/**
 * Order and stock statuses and their hue (design brief: "Status colours across all apps").
 * STF-06: these never change with a brand's theme, so meaning stays consistent.
 */
export const statusHue = {
  placed: "sky",
  paid: "sky",
  assigned: "butter",
  packing: "butter",
  picked_up: "primary",
  out_for_delivery: "primary",
  delivered: "sage",
  near_expiry: "peach",
  low_stock: "peach",
  failed: "rose",
  issue: "rose",
} as const satisfies Record<string, Hue>;

/** A status with a fixed colour. */
export type Status = keyof typeof statusHue;
