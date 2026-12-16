---
name: "Micro-Stocking Network"
description: "Calm, minimalist warm-ivory and rich-pastel design system for Pune same-day D2C micro-stocking across Storefront, Stockist app, Brand portal, and Ops console."
---

## Overview

A calm, premium, high-trust interface system built for a same-day D2C delivery network in Pune, India. Warm ivory backgrounds, crisp white cards, deep ink typography, and six rich pastel accents keep every screen focused on one primary action with minimal taps. On customer Storefronts, the D2C brand's identity leads while the underlying network stays nearly invisible; in the Stockist app, generous 18px body type, 56px touch targets, and camera-first flows support homemakers and retirees; in the Brand portal and Ops console, information-dense views remain quiet and scannable.

## Colors

The palette pairs warm ivory grounds and pure white card surfaces with six rich pastel hues. Each hue has three tones: a soft **tint** for backgrounds and pills, a **mid** tone for fills and buttons, and a **deep** tone for high-contrast text and icons. Never place pastel text on a pastel background; every foreground-on-background pair clears WCAG AA (4.5:1). Status is always paired with a text label.

```yaml
colors:
  primary: "#C9BEF2"
  on-primary: "#2E2466"
  primary-tint: "#EEEAFB"
  surface: "#FAF7F2"
  on-surface: "#2B2A33"
  surface-container-lowest: "#FFFFFF"
  surface-container-low: "#F5F1EA"
  surface-container: "#EFEAE1"
  on-surface-variant: "#6E6C78"
  outline: "#ECE7DF"
  outline-variant: "#D9D2C7"
  sage: "#B5D3BD"
  on-sage: "#2F5B3E"
  sage-tint: "#E4F0E7"
  peach: "#F5C6AE"
  on-peach: "#8A3F1F"
  peach-tint: "#FCEDE4"
  butter: "#F2DE9B"
  on-butter: "#6B5413"
  butter-tint: "#FBF4DC"
  sky: "#B9D3EE"
  on-sky: "#25507A"
  sky-tint: "#E6F0FA"
  rose: "#F0B9C4"
  on-rose: "#8E2F44"
  rose-tint: "#FBE8EC"
```

## Typography

**Plus Jakarta Sans** is used for all Latin text, paired with **Noto Sans Devanagari** for Hindi and Marathi support. Prices, quantities, and counts use `tabular-nums`. All layouts accommodate 130% phone text-size scaling and ~30% wider Devanagari labels.

Icons: Material Symbols Rounded

```yaml
typography:
  display:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 34px
    letterSpacing: -0.3px
  title:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 22px
    fontWeight: 700
    lineHeight: 28px
    letterSpacing: -0.2px
  heading:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 18px
    fontWeight: 600
    lineHeight: 24px
  body:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 16px
    fontWeight: 400
    lineHeight: 24px
  body-stockist:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 18px
    fontWeight: 400
    lineHeight: 26px
  small:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 14px
    fontWeight: 500
    lineHeight: 20px
  caption:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
```

## Layout & Spacing

Built on a strict **8-point grid** with **20px** outer screen padding on mobile and **32px** on desktop. Cards use **20px** internal padding. Mobile layouts use single-column or 2-column product grids with a single primary action anchored in the bottom thumb zone; desktop portals use a slim left navigation rail and calm multi-panel grids.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  card-pad: 20px
  gutter-xl: 24px
  desktop-pad: 32px
  section: 40px
```

## Elevation & Depth

Surfaces rely on tonal separation (white `#FFFFFF` cards on warm ivory `#FAF7F2`) and crisp **1px `#ECE7DF` borders** rather than heavy shadows. At most a whisper shadow (`0 1px 2px rgba(43, 42, 51, 0.06)`) is permitted on elevated sheets or sticky checkout bars. Gradients and decorative illustrations are avoided.

## Shapes

Generous, friendly rounding across containers and controls: **16px** for cards and bottom sheets, **14px** for primary and secondary buttons (52px tall on Storefront/Web, 56px tall in Stockist app), and **full pill (`9999px`)** for status badges and filter chips.

```yaml
rounded:
  sm: 8px
  DEFAULT: 14px
  button: 14px
  card: 16px
  full: 9999px
```

## Motion & Micro-interaction

Motion is quiet, fast, and purposeful—supporting auto-advance after scans or OTPs, bottom-sheet transitions, and 5-second undo toasts instead of modal confirmation dialogs.

```yaml
motion:
  state-change:
    duration: 120ms
    delay: 0ms
    timingFunction: ease-out
  sheet-enter:
    duration: 240ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  sheet-exit:
    duration: 160ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone:** Plain, warm, and short ("Ready for pickup", not "Order status updated to dispatched").
- **Brand vs. Network:** Customer Storefront screens speak as the brand; the network name appears only in tiny muted footer text.
- **Formatting:** Indian currency format (`₹1,25,000`), 12-hour time (`6:00 pm`), and short dates (`16 Dec`).
- **Errors & Guidance:** Every error states what to do next in one line ("Use the batch expiring Jan 2028 first").
- **Restraint:** No marketing banners, pop-ups, or upsells. Only fictional brands and people.

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Typography** → `@components/typography.html` — `typography-display`, `typography-body`, `typography-label`
