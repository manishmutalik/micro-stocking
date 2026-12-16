/**
 * Brand sign-in and the start of sign-up: one phone OTP form for both. New phones continue to the
 * sign-up wizard, phones that already belong to a brand go to their onboarding status.
 *
 * App: Brand portal.
 */
import { Card } from "@microstock/ui";
import { PhoneSignIn } from "@/features/auth/PhoneSignIn";

/** The sign-in page. */
export default function SignInPage() {
  return (
    <main className="mx-auto flex min-h-screen max-w-md flex-col justify-center gap-gutter-xl p-card-pad">
      <header className="flex flex-col gap-gutter-sm">
        <p className="text-caption text-on-surface-variant">Micro-Stocking Network · Brand portal</p>
        <h1 className="text-display">Sign in or sign up</h1>
        <p className="text-body text-on-surface-variant">Use the mobile number you run your brand with.</p>
      </header>
      <Card>
        <PhoneSignIn />
      </Card>
    </main>
  );
}
