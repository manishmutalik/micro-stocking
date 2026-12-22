/**
 * Opens the browser's print dialog, for carton labels and statements.
 *
 * Feature: stock. App: Brand portal.
 */
"use client";

import { Button } from "@microstock/ui";

/** The print button (hidden on paper). */
export function PrintButton({ label = "Print labels" }: { readonly label?: string }) {
  return (
    <Button className="print:hidden" onClick={() => window.print()}>
      {label}
    </Button>
  );
}
