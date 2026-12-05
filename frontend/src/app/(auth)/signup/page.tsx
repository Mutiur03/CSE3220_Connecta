import type { Metadata } from "next";
import { redirect } from "next/navigation";
import SignupForm from "@/components/auth/signup-form";
import { signup } from "@/lib/auth/auth-actions";
import { isSetupRequired } from "@/lib/auth/setup";
import AuthShell, { AuthSwitch } from "../auth-shell";

export const metadata: Metadata = { title: "Create account" };

type SignupSearchParams = Promise<{ next?: string | string[] }>;

export default function SignupPage({
  searchParams,
}: {
  searchParams: SignupSearchParams;
}) {
  return (
    <AuthShell
      title="Create your admin account"
      description="Admins create organizations and invite their team by email"
    >
      <SignupFormWithNext searchParams={searchParams} />
    </AuthShell>
  );
}

async function SignupFormWithNext({
  searchParams,
}: {
  searchParams: SignupSearchParams;
}) {
  if (await isSetupRequired()) redirect("/setup");
  const { next } = await searchParams;
  const target = typeof next === "string" ? next : "";
  return (
    <div className="flex flex-col gap-4">
      <SignupForm
        action={signup}
        submitLabel="Create account"
        pendingLabel="Creating account…"
        next={target}
      />
      <AuthSwitch
        question="Already have an account?"
        href={target ? `/login?next=${encodeURIComponent(target)}` : "/login"}
        action="Sign in"
      />
    </div>
  );
}
