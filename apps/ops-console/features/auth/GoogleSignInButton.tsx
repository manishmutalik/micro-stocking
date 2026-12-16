/**
 * "Sign in with Google" using Google Identity Services. Google returns an ID token in the browser,
 * which goes straight to the server action; the backend verifies it (IDN-05).
 *
 * Feature: auth. App: Ops console.
 */
"use client";

import Script from "next/script";
import { useRef, useState } from "react";
import { signInWithGoogle } from "./actions";

interface GoogleIdentity {
  accounts: {
    id: {
      initialize(options: { client_id: string; callback: (response: { credential: string }) => void }): void;
      renderButton(element: HTMLElement, options: Record<string, unknown>): void;
    };
  };
}

/** Renders Google's button for the given OAuth client ID. */
export function GoogleSignInButton({ clientId }: { readonly clientId: string }) {
  const container = useRef<HTMLDivElement>(null);
  const [error, setError] = useState<string>();

  function render() {
    const google = (window as unknown as { google?: GoogleIdentity }).google;
    if (!google || !container.current) return;
    google.accounts.id.initialize({
      client_id: clientId,
      callback: ({ credential }) => {
        void signInWithGoogle(credential).then((state) => setError(state.error));
      },
    });
    google.accounts.id.renderButton(container.current, { theme: "outline", size: "large", width: 320 });
  }

  return (
    <div className="flex flex-col gap-gutter-sm">
      <Script src="https://accounts.google.com/gsi/client" strategy="afterInteractive" onLoad={render} />
      <div ref={container} />
      {error ? (
        <p role="alert" className="text-small text-on-rose">
          {error}
        </p>
      ) : null}
    </div>
  );
}
