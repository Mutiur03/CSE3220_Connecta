"use server";

import { revalidatePath } from "next/cache";
import { setAssignable } from "./assignment-api";
import { actionErrorMessage } from "./org-errors";
import type { OrgActionState } from "./org-actions";
import { isUuid } from "./org-validation";
import { getAccessToken } from "./session";

/** An admin lets auto-assignment pick a member, or stops it. The team page and the assignee lists show it. */
export async function setAssignableAction(
  orgId: string,
  membershipId: string,
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  if (!isUuid(membershipId)) return { message: "Unknown member." };
  const assignable = formData.get("assignable") !== null;
  const accessToken = await getAccessToken(`/organizations/${orgId}/team`);
  try {
    await setAssignable(accessToken, orgId, membershipId, assignable);
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
  revalidatePath(`/organizations/${orgId}`, "layout");
  return { notice: assignable ? "Assignable." : "Not assignable." };
}
