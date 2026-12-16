# 0011. Design tokens come from the Stitch design system file

- Status: Accepted
- Date: 2026-12-16
- Rules: STF-06, CAT-07

## Decision

- `docs/design/design-system.md` is an unchanged copy of `micro_stocking_network_design_system.md`
  from the storefront design zip. It is the source for `packages/ui/src/tokens.ts`.
- The status → colour map comes from the design brief ("Status colours across all apps").
- `tokens.ts` generates `theme.css`, a Tailwind CSS v4 `@theme` block, so every web app gets the same
  utilities. Tests fail if `theme.css` drifts from `tokens.ts` or `tokens.ts` drifts from the design
  file, and prove every text/background pair meets 4.5:1.
- The stockist app (React Native) mirrors the values it needs in `apps/stockist-app/theme.ts`.
- Brand themes (step 2) override only the primary colour trio and the font; status colours never change.
