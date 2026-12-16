/**
 * Renders the design tokens as a Tailwind CSS v4 `@theme` block, so apps get utilities such as
 * `bg-primary`, `text-on-primary`, `rounded-card` and `p-card-pad` from one source.
 *
 * Brand themes (CAT-06, STF-06) override only `--color-primary`, `--color-on-primary`,
 * `--color-primary-tint` and `--font-sans` at runtime; status colours are never overridden.
 *
 * Module: packages/ui.
 */
import { colors, elevation, fontFamily, motion, radius, spacing, typography } from "./tokens.ts";

/** Returns the full contents of theme.css. */
export function renderThemeCss(): string {
  const lines: string[] = [
    "/* Generated from src/tokens.ts by scripts/generate-theme-css.ts. Do not edit by hand. */",
    "/* Source: docs/design/design-system.md (Micro-Stocking Network design system). */",
    "@theme {",
    "  --color-*: initial;",
  ];
  for (const [name, value] of Object.entries(colors)) lines.push(`  --color-${name}: ${value};`);
  lines.push(`  --font-sans: ${fontFamily.sans};`);
  for (const [name, style] of Object.entries(typography)) {
    lines.push(`  --text-${name}: ${style.fontSize}px;`);
    lines.push(`  --text-${name}--line-height: ${style.lineHeight}px;`);
    lines.push(`  --text-${name}--font-weight: ${style.fontWeight};`);
    if ("letterSpacing" in style) lines.push(`  --text-${name}--letter-spacing: ${style.letterSpacing}px;`);
  }
  for (const [name, value] of Object.entries(spacing)) lines.push(`  --spacing-${name}: ${value}px;`);
  for (const [name, value] of Object.entries(radius)) {
    lines.push(name === "DEFAULT" ? `  --radius: ${value}px;` : `  --radius-${name}: ${value}px;`);
  }
  lines.push(`  --shadow-whisper: ${elevation.whisper};`);
  for (const [name, m] of Object.entries(motion)) {
    lines.push(`  --ease-${name}: ${m.easing};`);
    lines.push(`  --duration-${name}: ${m.duration};`);
  }
  lines.push("}", "");
  return lines.join("\n");
}
