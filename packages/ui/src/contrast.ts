/**
 * WCAG 2.x contrast helpers. Used to check the design system's own pairs and, from step 2, brand
 * colours (CAT-07: text on any brand colour must reach at least 4.5:1).
 *
 * Module: packages/ui. Rules: CAT-07.
 */

/** Minimum contrast for normal body text (WCAG AA). */
export const MIN_TEXT_CONTRAST = 4.5;

/**
 * Relative luminance of a `#RRGGBB` colour.
 *
 * @throws Error if `hex` is not a 6-digit hex colour
 */
export function relativeLuminance(hex: string): number {
  const match = /^#([0-9a-f]{6})$/i.exec(hex);
  if (!match?.[1]) throw new Error(`Expected a #RRGGBB colour, got "${hex}"`);
  const value = Number.parseInt(match[1], 16);
  const channels = [(value >> 16) & 0xff, (value >> 8) & 0xff, value & 0xff].map((c) => {
    const s = c / 255;
    return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
  });
  const [r = 0, g = 0, b = 0] = channels;
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** Contrast ratio between two colours, from 1 (none) to 21 (black on white). */
export function contrastRatio(foreground: string, background: string): number {
  const a = relativeLuminance(foreground);
  const b = relativeLuminance(background);
  const [light, dark] = a > b ? [a, b] : [b, a];
  return (light + 0.05) / (dark + 0.05);
}

/** True when `foreground` text is readable on `background` (CAT-07: at least 4.5:1). */
export function isReadable(foreground: string, background: string): boolean {
  return contrastRatio(foreground, background) >= MIN_TEXT_CONTRAST;
}
