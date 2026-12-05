"use client";

import { useActionState, useRef } from "react";
import { resetPassword } from "@/lib/auth/password-actions";
import { alertText } from "@/lib/shared/org-form-state";
import { PASSWORD_MIN } from "@/lib/shared/validation";
import PasswordField from "../shared/password-field";
import { Alert } from "../ui/alert";
import { Button, PendingLabel } from "../ui/button";
import { useFocusInvalidField } from "../shared/use-focus-invalid-field";

export default function ResetPasswordForm({ token }: { token: string }) {
  const [state, action, pending] = useActionState(resetPassword, {});
  const formRef = useRef<HTMLFormElement>(null);
  useFocusInvalidField(formRef, state.errors);
  const alert = alertText(state);

  return (
    <form
      ref={formRef}
      action={action}
      noValidate
      aria-busy={pending || undefined}
      className="flex w-full flex-col gap-4"
    >
      <input type="hidden" name="token" value={token} />
      <PasswordField
        id="new-password"
        name="newPassword"
        label="New password"
        autoComplete="new-password"
        hint={`At least ${PASSWORD_MIN} characters.`}
        error={state.errors?.newPassword}
      />
      <PasswordField
        id="confirm-password"
        name="confirmPassword"
        label="Confirm new password"
        autoComplete="new-password"
        error={state.errors?.confirmPassword}
      />
      {alert && <Alert tone="danger">{alert}</Alert>}
      <Button type="submit" variant="primary" block disabled={pending}>
        <PendingLabel
          pending={pending}
          busy="Saving…"
          idle="Set new password"
        />
      </Button>
    </form>
  );
}
