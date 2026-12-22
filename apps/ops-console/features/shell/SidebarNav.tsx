/**
 * The sidebar's section links; highlights the current section.
 *
 * Feature: shell. App: Ops console.
 */
"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";

const sections = [
  { href: "/", label: "Home" },
  { href: "/exceptions", label: "Exceptions" },
  { href: "/dispatch", label: "Dispatch" },
  { href: "/approvals", label: "Approvals" },
  { href: "/messages", label: "Messages" },
  { href: "/finance", label: "Finance" },
] as const;

/** Section links (only those built so far; map, stock and settings come later). */
export function SidebarNav() {
  const path = usePathname();
  return (
    <nav aria-label="Sections" className="flex flex-col gap-gutter-xs">
      {sections.map((section) => {
        const current = section.href === "/" ? path === "/" : path.startsWith(section.href);
        return (
          <Link
            key={section.href}
            href={section.href}
            aria-current={current ? "page" : undefined}
            className="rounded-sm px-gutter-md py-gutter-sm text-small aria-[current=page]:bg-primary-tint aria-[current=page]:font-semibold aria-[current=page]:text-on-primary"
          >
            {section.label}
          </Link>
        );
      })}
    </nav>
  );
}
