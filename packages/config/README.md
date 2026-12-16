# @microstock/config

Shared tooling configuration, so every TypeScript package in the monorepo follows the same
coding standards (handover: "TypeScript in strict mode with ESLint and Prettier").

| Export                                     | Use it in                                                                           |
| ------------------------------------------ | ----------------------------------------------------------------------------------- |
| `@microstock/config/eslint/base`           | Any TypeScript package: `export { default } from "@microstock/config/eslint/base";` |
| `@microstock/config/eslint/next`           | Next.js apps (adds Next.js and Core Web Vitals rules)                               |
| `@microstock/config/tsconfig/base.json`    | Strict TypeScript base (`strict`, `noUncheckedIndexedAccess`)                       |
| `@microstock/config/tsconfig/library.json` | React libraries such as `@microstock/ui`                                            |
| `@microstock/config/tsconfig/next.json`    | Next.js apps                                                                        |
| `@microstock/config/tsconfig/node.json`    | Node services and scripts (fake servers, Shopify app)                               |
| `@microstock/config/prettier`              | Root `.prettierrc.json` points here                                                 |

Change a rule here, not in an app, so all apps stay consistent.
