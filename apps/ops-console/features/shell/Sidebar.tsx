/**
 * Slim left sidebar of the ops console (design O1/O4). Only the sections built so far are listed;
 * the map, dispatch, stock, finance and settings sections join in later build steps.
 *
 * Feature: shell. App: Ops console.
 */
import { signOut } from "@/features/auth/actions";
import { SidebarNav } from "./SidebarNav";

/** The sidebar, with the pending-approvals count under the city name. */
export function Sidebar({ pendingApprovals }: { readonly pendingApprovals: number }) {
  return (
    <aside className="flex w-56 shrink-0 flex-col gap-gutter-xl border-r border-outline bg-surface-container-lowest p-gutter-lg">
      <div className="flex items-center gap-gutter-md">
        <span
          aria-hidden
          className="flex size-10 items-center justify-center rounded-sm bg-primary text-heading text-on-primary"
        >
          M
        </span>
        <div className="flex flex-col">
          <span className="text-small font-semibold">Local ops</span>
          <span className="text-caption text-on-surface-variant">
            {pendingApprovals} pending approval{pendingApprovals === 1 ? "" : "s"}
          </span>
        </div>
      </div>
      <SidebarNav />
      <form action={signOut} className="mt-auto">
        <button type="submit" className="text-small text-on-surface-variant underline">
          Sign out
        </button>
      </form>
    </aside>
  );
}
