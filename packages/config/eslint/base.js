// Shared ESLint flat config for every TypeScript package (coding standards: strict TypeScript,
// ESLint and Prettier). Formatting is left to Prettier.
import js from "@eslint/js";
import prettier from "eslint-config-prettier";
import globals from "globals";
import tseslint from "typescript-eslint";

/** Base rules: recommended JS + strict TypeScript, no formatting rules. */
export default tseslint.config(
  { ignores: ["**/dist/**", "**/.next/**", "**/node_modules/**", "**/*.d.ts", "**/.expo/**"] },
  js.configs.recommended,
  ...tseslint.configs.strict,
  {
    languageOptions: { globals: { ...globals.node, ...globals.browser } },
    rules: {
      // No magic numbers in business code: prices and limits come from Business settings via the API.
      "@typescript-eslint/no-unused-vars": ["error", { argsIgnorePattern: "^_" }],
      eqeqeq: ["error", "always"],
    },
  },
  prettier,
);
