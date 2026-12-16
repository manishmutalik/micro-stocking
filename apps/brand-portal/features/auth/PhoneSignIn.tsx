/**
 * Two-step phone sign-in: mobile number, then the 6-digit code from the SMS.
 *
 * Feature: auth. App: Brand portal. Rules: IDN-01.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState } from "react";
import { requestCode, verifyCode, type OtpState } from "./actions";

const inputClass =
  "h-12 rounded-sm border border-outline-variant bg-surface-container-lowest px-gutter-md text-body";

/** The sign-in form. */
export function PhoneSignIn() {
  const [requested, request, requesting] = useActionState<OtpState, FormData>(requestCode, {});
  const [verified, verify, verifying] = useActionState<OtpState, FormData>(verifyCode, {});
  const error = verified.error ?? requested.error;

  if (!requested.challengeId) {
    return (
      <form action={request} className="flex flex-col gap-gutter-md">
        <label className="flex flex-col gap-gutter-xs text-small">
          Mobile number
          <input
            name="phone"
            type="tel"
            inputMode="tel"
            autoComplete="tel"
            required
            placeholder="98100 00000"
            className={inputClass}
          />
        </label>
        {error ? <ErrorLine text={error} /> : null}
        <Button type="submit" disabled={requesting}>
          {requesting ? "Sending…" : "Send code"}
        </Button>
      </form>
    );
  }
  return (
    <form action={verify} className="flex flex-col gap-gutter-md">
      <input type="hidden" name="challengeId" value={requested.challengeId} />
      <p className="text-small text-on-surface-variant">We sent a 6-digit code to {requested.phone}.</p>
      {requested.devCode ? (
        <p className="rounded-sm bg-butter-tint px-gutter-md py-gutter-sm text-small text-on-butter">
          Development: your code is {requested.devCode}
        </p>
      ) : null}
      <label className="flex flex-col gap-gutter-xs text-small">
        Code
        <input
          name="code"
          inputMode="numeric"
          autoComplete="one-time-code"
          required
          maxLength={6}
          className={inputClass}
        />
      </label>
      {error ? <ErrorLine text={error} /> : null}
      <Button type="submit" disabled={verifying}>
        {verifying ? "Checking…" : "Continue"}
      </Button>
    </form>
  );
}

function ErrorLine({ text }: { readonly text: string }) {
  return (
    <p role="alert" className="text-small text-on-rose">
      {text}
    </p>
  );
}
