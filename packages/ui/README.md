# @microstock/ui

The shared web design system for the Storefront, Brand portal and Ops console.

**Source of truth:** [`docs/design/design-system.md`](../../docs/design/design-system.md), copied
unchanged from the Stitch storefront design zip (`micro_stocking_network_design_system.md`), plus
the status colour map from the design brief.

## What's inside

| File              | Purpose                                                                                   |
| ----------------- | ----------------------------------------------------------------------------------------- |
| `src/tokens.ts`   | Colours, type scale, spacing, radii, control heights, elevation, motion, status → hue map |
| `src/theme.css`   | Tailwind CSS v4 `@theme` block generated from `tokens.ts` (`pnpm generate:theme`)         |
| `src/contrast.ts` | WCAG contrast helpers (CAT-07: text on any colour must reach 4.5:1)                       |
| `src/format.ts`   | `formatInr(paise)`: display only; the front end never calculates money (STF-03)           |
| `src/components/` | `Button`, `Card`, `StatusBadge`                                                           |

## Using it in an app

```css
/* app/globals.css */
@import "tailwindcss";
@import "@microstock/ui/theme.css";
@source "../../../packages/ui/src";
```

Then use token utilities such as `bg-surface`, `text-on-surface`, `bg-primary text-on-primary`,
`rounded-card`, `p-card-pad`, `text-title`.

## Rules this package supports

- **STF-06**: brand themes override only `--color-primary`, `--color-on-primary`,
  `--color-primary-tint` and `--font-sans`. Status colours (`statusHue`) never change per brand.
- **CAT-07**: `isReadable()` is the check the catalogue module will use for brand colours; tests
  prove every pair in the design system already passes.

## Changing a token

1. Edit `src/tokens.ts` (and `docs/design/design-system.md` if the design itself changed).
2. Run `pnpm --filter @microstock/ui generate:theme`.
3. Run `pnpm --filter @microstock/ui test`: it fails if `theme.css` or the design doc drifted.
