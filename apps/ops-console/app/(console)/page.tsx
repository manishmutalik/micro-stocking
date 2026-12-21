/**
 * Ops console home: shows whether the backend answers and how much seed data it holds, with a link
 * to the approvals queue.
 */
import { Card } from "@microstock/ui";
import Link from "next/link";
import { BackendStatus } from "@/features/system-status/BackendStatus";

// Read the backend status on every request, not at build time.
export const dynamic = "force-dynamic";

/** The home page. */
export default function HomePage() {
  return (
    <main className="mx-auto flex max-w-2xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <header className="flex flex-col gap-gutter-sm">
        <p className="text-caption text-on-surface-variant">Micro-Stocking Network · Module 12</p>
        <h1 className="text-display">Ops console</h1>
        <p className="text-body text-on-surface-variant">
          Work through problems in{" "}
          <Link href="/exceptions" className="underline">
            Exceptions
          </Link>
          , follow today&apos;s trips on the{" "}
          <Link href="/dispatch" className="underline">
            Dispatch
          </Link>{" "}
          board, and review applications in{" "}
          <Link href="/approvals" className="underline">
            Approvals
          </Link>
          . Money and settings arrive in later build steps.
        </p>
      </header>
      <Card>
        <h2 className="text-heading mb-gutter-md">Local services</h2>
        <BackendStatus />
      </Card>
    </main>
  );
}
