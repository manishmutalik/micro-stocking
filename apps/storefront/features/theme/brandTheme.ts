/**
 * Turns a brand theme (design tokens from the catalogue, CAT-06) into inline CSS variables that
 * recolour the page server-side, so there is no flash of the default lavender (STF-06). Status
 * colours are not part of a theme and stay the same for every brand.
 *
 * Feature: theme. App: Storefront.
 */
import type { CSSProperties } from "react";
import type { StorefrontPage } from "@/lib/backend";

// Each approved font is loaded once in the root layout as a CSS variable.
const FONT_VARIABLES: Record<string, string> = {
  PLUS_JAKARTA_SANS: "var(--font-jakarta)",
  FRAUNCES: "var(--font-fraunces)",
  LORA: "var(--font-lora)",
  DM_SANS: "var(--font-dm-sans)",
};

/** Inline style for the brand's page wrapper. */
export function brandThemeStyle(theme: StorefrontPage["theme"]): CSSProperties {
  const variables: Record<string, string> = {};
  for (const [name, value] of Object.entries(theme.tokens)) {
    if (name.startsWith("--color-")) variables[name] = value;
  }
  // Brand colours keep the default accent when the brand set none.
  variables["--color-accent"] ??= "var(--color-primary-tint)";
  variables["--color-on-accent"] ??= "var(--color-on-primary)";
  variables["--brand-font"] =
    `${FONT_VARIABLES[theme.font] ?? FONT_VARIABLES.PLUS_JAKARTA_SANS}, var(--font-devanagari), serif`;
  return variables as CSSProperties;
}
