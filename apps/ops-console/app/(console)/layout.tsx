/**
 * Layout for every signed-in ops console page: the sidebar on the left, the page on the right.
 * Signed-out visitors are sent to sign-in.
 *
 * App: Ops console.
 */
import type { ReactNode } from "react";
import { Sidebar } from "@/features/shell/Sidebar";
import { backend } from "@/lib/session";

export const dynamic = "force-dynamic";

/** Wraps console pages with the sidebar. */
export default async function ConsoleLayout({ children }: { readonly children: ReactNode }) {
  const api = await backend();
  const [stockists, brands] = await Promise.all([
    api.GET("/api/v1/stockists/applications", { cache: "no-store" }).catch(() => undefined),
    api.GET("/api/v1/brands", { cache: "no-store" }).catch(() => undefined),
  ]);
  const pending = (stockists?.data?.length ?? 0) + (brands?.data?.length ?? 0);
  return (
    <div className="flex min-h-screen">
      <Sidebar pendingApprovals={pending} />
      <div className="min-w-0 flex-1">{children}</div>
    </div>
  );
}
