import type { Metadata } from "next";
import ForgotPasswordForm from "@/components/auth/forgot-password-form";
import AuthShell, { AuthSwitch } from "../auth-shell";

export const metadata: Metadata = { title: "Forgot password" };

export default function ForgotPasswordPage() {
  return (
    <AuthShell
      title="Reset your password"
      description="Enter your email and we will send you a link to choose a new one"
    >
      <div className="flex flex-col gap-4">
        <ForgotPasswordForm />
        <AuthSwitch
          question="Remembered it?"
          href="/login"
          action="Back to sign in"
        />
      </div>
    </AuthShell>
  );
}
