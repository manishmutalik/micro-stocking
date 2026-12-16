/**
 * Brand portal home: sign up or sign in, plus the local services check. The brand dashboard (B1)
 * arrives with stock and orders in later build steps.
 */
import { Card } from "@microstock/ui";
import Link from "next/link";
import { BackendStatus } from "@/features/system-status/BackendStatus";

// Read the backend status on every request, not at build time.
export const dynamic = "force-dynamic";

/** The shell page. */
export default function HomePage() {
  return (
    <main className="mx-auto flex max-w-2xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <header className="flex flex-col gap-gutter-sm">
        <p className="text-caption text-on-surface-variant">Micro-Stocking Network · Module 11</p>
        <h1 className="text-display">Brand portal</h1>
        <p className="text-body text-on-surface-variant">
          The self-serve web app where brands sign up, manage products and stock, and see orders and
          statements.
        </p>
        <Link
          href="/sign-in"
          className="mt-gutter-md flex h-13 w-fit items-center rounded-button bg-primary px-gutter-xl font-semibold text-on-primary"
        >
          Sign up or sign in
        </Link>
      </header>
      <Card>
        <h2 className="text-heading mb-gutter-md">Local services</h2>
        <BackendStatus />
      </Card>
    </main>
  );
}
