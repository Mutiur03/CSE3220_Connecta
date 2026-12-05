import { useEffect, type RefObject } from "react";
import type { OrgActionState } from "@/lib/org/org-actions";
import { firstFieldError } from "@/lib/shared/org-form-state";

export function useFocusInvalidField(
  formRef: RefObject<HTMLFormElement | null>,
  errors: OrgActionState["errors"],
) {
  useEffect(() => {
    if (firstFieldError(errors) === undefined) return;
    formRef.current
      ?.querySelector<HTMLElement>('[aria-invalid="true"]')
      ?.focus();
  }, [formRef, errors]);
}
