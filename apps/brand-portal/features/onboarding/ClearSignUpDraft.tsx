/**
 * Clears the saved sign-up answers once the brand exists.
 *
 * Feature: onboarding. App: Brand portal.
 */
"use client";

import { useEffect } from "react";
import { DRAFT_KEY } from "./SignUpWizard";

/** Renders nothing; removes the draft on mount. */
export function ClearSignUpDraft() {
  useEffect(() => window.localStorage.removeItem(DRAFT_KEY), []);
  return null;
}
