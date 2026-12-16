// Next.js config for the Brand portal (Module 11).
import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Workspace packages ship TypeScript source; Next compiles them.
  transpilePackages: ["@microstock/ui", "@microstock/api-client"],
  poweredByHeader: false,
  experimental: {
    // Sign-up sends three documents of up to 10 MB each in one server action.
    serverActions: { bodySizeLimit: "32mb" },
  },
};

export default nextConfig;
