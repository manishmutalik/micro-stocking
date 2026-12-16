// Tests for the design tokens. Rules: CAT-07 (4.5:1 text contrast), STF-06 (fixed status colours).
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { colors, contrastRatio, formatInr, hues, isReadable, statusHue } from "../src/index.ts";
import { renderThemeCss } from "../src/theme-css.ts";

describe("design tokens", () => {
  it.each(hues)("text tone on-%s is readable on its fill and tint (CAT-07)", (hue) => {
    const text = colors[`on-${hue}`];
    expect(contrastRatio(text, colors[hue])).toBeGreaterThanOrEqual(4.5);
    expect(contrastRatio(text, colors[`${hue}-tint`])).toBeGreaterThanOrEqual(4.5);
  });

  it("body and muted text are readable on every surface (CAT-07)", () => {
    for (const surface of ["surface", "surface-container-lowest", "surface-container-low"] as const) {
      expect(isReadable(colors["on-surface"], colors[surface])).toBe(true);
      expect(isReadable(colors["on-surface-variant"], colors[surface])).toBe(true);
    }
  });

  it("maps every status to one of the six hues, independent of brand themes (STF-06)", () => {
    expect(statusHue.delivered).toBe("sage");
    expect(statusHue.failed).toBe("rose");
    expect(statusHue.paid).toBe("sky");
    expect(statusHue.packing).toBe("butter");
    for (const hue of Object.values(statusHue)) expect(hues).toContain(hue);
  });

  it("theme.css is up to date with tokens.ts", () => {
    const onDisk = readFileSync(resolve(process.cwd(), "src/theme.css"), "utf8");
    expect(onDisk).toBe(renderThemeCss());
  });

  it("matches the colours in docs/design/design-system.md", () => {
    const doc = readFileSync(resolve(process.cwd(), "../../docs/design/design-system.md"), "utf8");
    for (const [name, value] of Object.entries(colors)) {
      expect(doc).toContain(`${name}: "${value}"`);
    }
  });
});

describe("formatInr", () => {
  it("formats paise in the Indian numbering system", () => {
    expect(formatInr(12_500_000)).toBe("₹1,25,000");
    expect(formatInr(5950)).toBe("₹59.50");
  });

  it("refuses fractional paise", () => {
    expect(() => formatInr(10.5)).toThrow();
  });
});
