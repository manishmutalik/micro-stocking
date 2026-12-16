/**
 * Staff sign-in. Staff sign in only through single sign-on (IDN-05): Google Workspace when
 * `GOOGLE_CLIENT_ID` is set. For local development, `OPS_DEV_SIGN_IN=true` adds a form for the
 * seeded staff emails.
 *
 * App: Ops console.
 */
import { Card } from "@microstock/ui";
import { DevSignInForm } from "@/features/auth/DevSignInForm";
import { GoogleSignInButton } from "@/features/auth/GoogleSignInButton";

export const dynamic = "force-dynamic";

/** The sign-in page. */
export default async function SignInPage({
  searchParams,
}: {
  readonly searchParams: Promise<{ expired?: string }>;
}) {
  const { expired } = await searchParams;
  const googleClientId = process.env.GOOGLE_CLIENT_ID;
  const devSignIn = process.env.OPS_DEV_SIGN_IN === "true";
  return (
    <main className="mx-auto flex min-h-screen max-w-md flex-col justify-center gap-gutter-xl p-card-pad">
      <header className="flex flex-col gap-gutter-sm">
        <p className="text-caption text-on-surface-variant">Micro-Stocking Network</p>
        <h1 className="text-display">Ops console</h1>
        <p className="text-body text-on-surface-variant">Sign in with your work account.</p>
      </header>
      <Card className="flex flex-col gap-gutter-lg">
        {expired ? (
          <p className="text-small text-on-surface-variant">Your session ended. Please sign in again.</p>
        ) : null}
        {googleClientId ? <GoogleSignInButton clientId={googleClientId} /> : null}
        {devSignIn ? <DevSignInForm /> : null}
        {!googleClientId && !devSignIn ? (
          <p className="text-small text-on-surface-variant">
            Single sign-on is not set up. Set <code>GOOGLE_CLIENT_ID</code>, or{" "}
            <code>OPS_DEV_SIGN_IN=true</code> for local development.
          </p>
        ) : null}
      </Card>
    </main>
  );
}
