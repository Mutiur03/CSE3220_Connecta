"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { ApiError } from "../shared/api";
import { actionErrorMessage } from "../org/org-errors";
import type { OrgActionState } from "../org/org-actions";
import {
  changePassword as apiChangePassword,
  requestPasswordReset as apiRequestPasswordReset,
  resetPassword as apiResetPassword,
} from "./password-api";
import { getAccessToken } from "./session";
import {
  validateForgotPassword,
  validatePasswordChange,
  validateResetPassword,
} from "../shared/validation";

const SETTINGS_PAGE = "/settings";
const UNPROCESSABLE = 422;

const WRONG_CURRENT = "The current password is incorrect";
const UNCHANGED = "The new password must differ from the current one";

const field = (formData: FormData, name: string) =>
  String(formData.get(name) ?? "");

export async function changePassword(
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const current = field(formData, "currentPassword");
  const next = field(formData, "newPassword");
  const confirm = field(formData, "confirmPassword");

  const errors = validatePasswordChange(current, next, confirm);
  if (Object.keys(errors).length > 0) return { errors };

  const accessToken = await getAccessToken(SETTINGS_PAGE);
  try {
    await apiChangePassword(accessToken, current, next);
  } catch (error) {
    if (error instanceof ApiError && error.status === UNPROCESSABLE) {
      if (error.message === WRONG_CURRENT)
        return { errors: { currentPassword: `${error.message}.` } };
      if (error.message === UNCHANGED)
        return { errors: { newPassword: `${error.message}.` } };
    }
    return { message: actionErrorMessage(error) };
  }
  revalidatePath(SETTINGS_PAGE);
  return { notice: "Password changed. Your other devices were signed out." };
}

export async function requestPasswordReset(
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const email = field(formData, "email").trim();
  const errors = validateForgotPassword(email);
  if (Object.keys(errors).length > 0) return { errors, values: { email } };

  try {
    await apiRequestPasswordReset(email);
  } catch (error) {
    return { message: actionErrorMessage(error), values: { email } };
  }
  return {
    notice: `If ${email} has an account, a reset link is on its way. It works for one hour.`,
  };
}

const LINK_INVALID = "This password reset link is invalid or has expired";

export async function resetPassword(
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const token = field(formData, "token");
  const next = field(formData, "newPassword");
  const confirm = field(formData, "confirmPassword");

  const errors = validateResetPassword(next, confirm);
  if (Object.keys(errors).length > 0) return { errors };

  try {
    await apiResetPassword(token, next);
  } catch (error) {
    if (
      error instanceof ApiError &&
      error.status === UNPROCESSABLE &&
      error.message === LINK_INVALID
    )
      return { message: `${error.message}. Ask for a new link.` };
    return { message: actionErrorMessage(error) };
  }
  redirect("/login?reset=1");
}
