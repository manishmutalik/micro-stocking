// Next.js config for the Ops console (Module 12).
import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Workspace packages ship TypeScript source; Next compiles them.
  transpilePackages: ["@microstock/ui", "@microstock/api-client"],
  poweredByHeader: false,
};

export default nextConfig;
