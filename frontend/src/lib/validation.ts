export type LoginErrors = { email?: string; password?: string };

/** Client-side checks so obvious mistakes never reach the backend. The backend validates again. */
export function validateLogin(email: string, password: string): LoginErrors {
  const errors: LoginErrors = {};
  if (!email) errors.email = "Enter your email address.";
  else if (!/^\S+@\S+\.\S+$/.test(email))
    errors.email = "Enter a valid email address.";
  if (!password) errors.password = "Enter your password.";
  return errors;
}

// Limits mirror the backend's RegisterRequest.
export const FULL_NAME_MAX = 150;
export const EMAIL_MAX = 255;
export const PASSWORD_MIN = 8;
export const PASSWORD_MAX = 72;

export type NewAccountErrors = { fullName?: string; password?: string };
export type SignupErrors = LoginErrors & NewAccountErrors;

/** The name and password rules shared by signup, setup and accepting an invitation as a new user. */
export function validateNewAccount(
  fullName: string,
  password: string,
): NewAccountErrors {
  const errors: NewAccountErrors = {};
  if (!fullName) errors.fullName = "Enter your full name.";
  else if (fullName.length > FULL_NAME_MAX)
    errors.fullName = `Use ${FULL_NAME_MAX} characters or fewer.`;
  if (!password) errors.password = "Enter a password.";
  else if (password.length < PASSWORD_MIN)
    errors.password = `Use at least ${PASSWORD_MIN} characters.`;
  else if (password.length > PASSWORD_MAX)
    errors.password = `Use ${PASSWORD_MAX} characters or fewer.`;
  return errors;
}

export function validateSignup(
  fullName: string,
  email: string,
  password: string,
): SignupErrors {
  const errors: SignupErrors = validateNewAccount(fullName, password);
  if (!email) errors.email = "Enter your email address.";
  else if (!/^\S+@\S+\.\S+$/.test(email) || email.length > EMAIL_MAX)
    errors.email = "Enter a valid email address.";
  return errors;
}

export type PasswordChangeErrors = {
  currentPassword?: string;
  newPassword?: string;
  confirmPassword?: string;
};

/** The rules for changing a password; the new one follows the same limits as signup. */
export function validatePasswordChange(
  current: string,
  next: string,
  confirm: string,
): PasswordChangeErrors {
  const errors: PasswordChangeErrors = {};
  if (!current) errors.currentPassword = "Enter your current password.";
  if (!next) errors.newPassword = "Enter a new password.";
  else if (next.length < PASSWORD_MIN)
    errors.newPassword = `Use at least ${PASSWORD_MIN} characters.`;
  else if (next.length > PASSWORD_MAX)
    errors.newPassword = `Use ${PASSWORD_MAX} characters or fewer.`;
  else if (next === current)
    errors.newPassword = "Choose a password different from the current one.";
  if (!confirm) errors.confirmPassword = "Repeat the new password.";
  else if (next && confirm !== next)
    errors.confirmPassword = "The passwords do not match.";
  return errors;
}

export function validateForgotPassword(email: string): { email?: string } {
  if (!email) return { email: "Enter your email address." };
  if (!/^\S+@\S+\.\S+$/.test(email) || email.length > EMAIL_MAX)
    return { email: "Enter a valid email address." };
  return {};
}

export type ResetPasswordErrors = {
  newPassword?: string;
  confirmPassword?: string;
};

/** The new password follows the same limits as signup; the link replaces the "current password" check. */
export function validateResetPassword(
  next: string,
  confirm: string,
): ResetPasswordErrors {
  const errors: ResetPasswordErrors = {};
  if (!next) errors.newPassword = "Enter a new password.";
  else if (next.length < PASSWORD_MIN)
    errors.newPassword = `Use at least ${PASSWORD_MIN} characters.`;
  else if (next.length > PASSWORD_MAX)
    errors.newPassword = `Use ${PASSWORD_MAX} characters or fewer.`;
  if (!confirm) errors.confirmPassword = "Repeat the new password.";
  else if (next && confirm !== next)
    errors.confirmPassword = "The passwords do not match.";
  return errors;
}
