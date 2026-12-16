// ESLint flat config for the Next.js apps: base rules plus Next.js's own rules.
import nextPlugin from "@next/eslint-plugin-next";
import base from "./base.js";

/** Base config plus Next.js recommended and Core Web Vitals rules (STF-04: fast pages). */
export default [
  ...base,
  {
    plugins: { "@next/next": nextPlugin },
    rules: {
      ...nextPlugin.configs.recommended.rules,
      ...nextPlugin.configs["core-web-vitals"].rules,
    },
  },
];
