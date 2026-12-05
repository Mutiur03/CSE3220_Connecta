import type { OrgActionState } from "../org/org-actions";

export function firstFieldError(
  errors: OrgActionState["errors"],
): string | undefined {
  return Object.values(errors ?? {}).find((message): message is string =>
    Boolean(message),
  );
}

export function alertText(state: OrgActionState): string | undefined {
  return state.message;
}
