/**
 * Ops console home: a build-step-1 shell that proves the app starts, uses the shared design system
 * and reaches the backend. Real features arrive in steps 2, 5 and 9.
 */
import { Card } from "@microstock/ui";
import { BackendStatus } from "@/features/system-status/BackendStatus";

// Read the backend status on every request, not at build time.
export const dynamic = "force-dynamic";

/** The shell page. */
export default function HomePage() {
  return (
    <main className="mx-auto flex max-w-2xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <header className="flex flex-col gap-gutter-sm">
        <p className="text-caption text-on-surface-variant">Micro-Stocking Network · Module 12</p>
        <h1 className="text-display">Ops console</h1>
        <p className="text-body text-on-surface-variant">
          The internal web app where the operations team runs approvals, dispatch, exceptions, money and
          settings.
        </p>
      </header>
      <Card>
        <h2 className="text-heading mb-gutter-md">Local services</h2>
        <BackendStatus />
      </Card>
    </main>
  );
}
