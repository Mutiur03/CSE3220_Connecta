import type { Metadata } from "next";
import { redirect } from "next/navigation";
import LoginForm from "@/components/auth/login-form";
import { Alert } from "@/components/ui/alert";
import { UNAVAILABLE_REASON } from "@/lib/shared/redirect";
import { isSetupRequired } from "@/lib/auth/setup";
import AuthShell, { AuthSwitch } from "../auth-shell";

export const metadata: Metadata = { title: "Sign in" };

type LoginSearchParams = {
  next?: string | string[];
  reason?: string | string[];
  reset?: string | string[];
};

export default function LoginPage({
  searchParams,
}: {
  searchParams: Promise<LoginSearchParams>;
}) {
  return (
    <AuthShell
      title="Sign in to Connecta"
      description="Pick up your team's conversations where you left them"
    >
      <LoginFormWithNext searchParams={searchParams} />
    </AuthShell>
  );
}

async function LoginFormWithNext({
  searchParams,
}: {
  searchParams: Promise<LoginSearchParams>;
}) {
  if (await isSetupRequired()) redirect("/setup");
  const { next, reason, reset } = await searchParams;
  const target = typeof next === "string" ? next : "";
  return (
    <div className="flex flex-col gap-4">
      {reason === UNAVAILABLE_REASON && (
        <Alert tone="danger">
          Connecta cannot reach the server right now. Try again in a few
          minutes.
        </Alert>
      )}
      {reset === "1" && (
        <Alert tone="success">
          Password changed. Sign in with your new password.
        </Alert>
      )}
      <LoginForm next={target} />
      <AuthSwitch
        question="New to Connecta?"
        href={target ? `/signup?next=${encodeURIComponent(target)}` : "/signup"}
        action="Create an account"
      />
    </div>
  );
}
