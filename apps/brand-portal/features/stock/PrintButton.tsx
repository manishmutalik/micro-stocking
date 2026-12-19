/**
 * Opens the browser's print dialog for the carton labels.
 *
 * Feature: stock. App: Brand portal.
 */
"use client";

import { Button } from "@microstock/ui";

/** The print button (hidden on paper). */
export function PrintButton() {
  return (
    <Button className="print:hidden" onClick={() => window.print()}>
      Print labels
    </Button>
  );
}
