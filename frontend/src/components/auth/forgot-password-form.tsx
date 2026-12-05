"use client";

import { useActionState, useRef } from "react";
import { requestPasswordReset } from "@/lib/auth/password-actions";
import { alertText } from "@/lib/shared/org-form-state";
import { Alert } from "../ui/alert";
import { Button, PendingLabel } from "../ui/button";
import { Field } from "../ui/field";
import { useFocusInvalidField } from "../shared/use-focus-invalid-field";

export default function ForgotPasswordForm() {
  const [state, action, pending] = useActionState(requestPasswordReset, {});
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
      <Field
        id="email"
        name="email"
        type="email"
        label="Email"
        placeholder="you@company.com"
        autoComplete="email"
        defaultValue={state.values?.email}
        error={state.errors?.email}
      />
      {alert && <Alert tone="danger">{alert}</Alert>}
      {state.notice && <Alert tone="success">{state.notice}</Alert>}
      <Button type="submit" variant="primary" block disabled={pending}>
        <PendingLabel
          pending={pending}
          busy="Sending…"
          idle="Send reset link"
        />
      </Button>
    </form>
  );
}
