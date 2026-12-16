// Generates src/theme.css (Tailwind v4 @theme block) from src/tokens.ts.
// Run: pnpm --filter @microstock/ui generate:theme
import { writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { renderThemeCss } from "../src/theme-css.ts";

const target = fileURLToPath(new URL("../src/theme.css", import.meta.url));
writeFileSync(target, renderThemeCss());
console.log(`Wrote ${target}`);
