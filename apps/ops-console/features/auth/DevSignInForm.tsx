/**
 * Local development sign-in: pick a seeded staff email. Shown only when `OPS_DEV_SIGN_IN=true`;
 * the backend accepts it only in its `local` and `test` profiles.
 *
 * Feature: auth. App: Ops console.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState } from "react";
import { signInForDevelopment, type SignInState } from "./actions";

/** Email field and button for the backend's `DEV` sign-in provider. */
export function DevSignInForm() {
  const [state, action, pending] = useActionState<SignInState, FormData>(signInForDevelopment, {});
  return (
    <form action={action} className="flex flex-col gap-gutter-md">
      <label className="flex flex-col gap-gutter-xs text-small">
        Staff email (development)
        <input
          name="email"
          type="email"
          required
          defaultValue="ops@microstock.example"
          className="h-12 rounded-sm border border-outline-variant bg-surface-container-lowest px-gutter-md text-body"
        />
      </label>
      {state.error ? (
        <p role="alert" className="text-small text-on-rose">
          {state.error}
        </p>
      ) : null}
      <Button type="submit" variant="secondary" disabled={pending}>
        {pending ? "Signing in…" : "Sign in for development"}
      </Button>
    </form>
  );
}
