import type { Metadata } from "next";
import ResetPasswordForm from "@/components/auth/reset-password-form";
import { Alert } from "@/components/ui/alert";
import AuthShell, { AuthSwitch } from "../auth-shell";

export const metadata: Metadata = { title: "Choose a new password" };

export default function ResetPasswordPage({
  searchParams,
}: {
  searchParams: Promise<{ token?: string | string[] }>;
}) {
  return (
    <AuthShell
      title="Choose a new password"
      description="You will be signed out of every device"
    >
      <ResetPasswordContent searchParams={searchParams} />
    </AuthShell>
  );
}

async function ResetPasswordContent({
  searchParams,
}: {
  searchParams: Promise<{ token?: string | string[] }>;
}) {
  const { token } = await searchParams;
  if (typeof token !== "string" || !token) {
    return (
      <div className="flex flex-col gap-4">
        <Alert tone="danger">
          This password reset link is incomplete. Ask for a new one.
        </Alert>
        <AuthSwitch
          question="Need a link?"
          href="/forgot-password"
          action="Reset your password"
        />
      </div>
    );
  }
  return <ResetPasswordForm token={token} />;
}
