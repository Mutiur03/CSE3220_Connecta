export type ButtonTone = "primary" | "secondary" | "danger" | "destructive";
export type BadgeTone = "neutral" | "accent" | "success" | "danger";
export type AlertTone = "info" | "success" | "danger";

const BUTTON_BASE =
  "inline-flex items-center justify-center gap-2 rounded-control text-sm font-medium whitespace-nowrap transition-[background-color,color,scale] duration-150 ease-out active:scale-[0.98] disabled:cursor-not-allowed disabled:opacity-50 motion-reduce:transition-none motion-reduce:active:scale-100 pointer-coarse:min-h-11";

const BUTTON_TONES: Record<ButtonTone, string> = {
  primary: "bg-primary text-surface hover:bg-primary/85",
  secondary: "border border-line bg-surface text-primary hover:bg-hover",
  destructive: "bg-danger-solid text-on-danger hover:bg-danger-solid/85",
  danger:
    "border border-line bg-surface text-danger hover:border-danger/50 hover:bg-danger/8",
};

export type ButtonSize = "md" | "sm";

const BUTTON_SIZES: Record<ButtonSize, string> = {
  md: "min-h-10 px-4",
  sm: "min-h-8 px-3",
};

export const buttonClasses = (
  tone: ButtonTone = "secondary",
  size: ButtonSize = "md",
) => `${BUTTON_BASE} ${BUTTON_SIZES[size]} ${BUTTON_TONES[tone]}`;

const FIELD_BASE =
  "w-full min-w-0 rounded-control border border-line-field bg-surface text-sm text-primary shadow-[0_1px_1px_rgb(0_0_0/0.03)] transition-[border-color,box-shadow] duration-150 ease-out placeholder:text-secondary hover:border-line-strong focus:border-accent focus:shadow-none focus:ring-3 focus:ring-accent/20 focus:outline-hidden disabled:cursor-not-allowed disabled:opacity-60 disabled:hover:border-line-field aria-invalid:border-danger aria-invalid:focus:ring-danger/20 motion-reduce:transition-none pointer-coarse:min-h-11";

export const fieldClasses = `${FIELD_BASE} min-h-10 px-3 py-2`;

export const fieldSmClasses = `${FIELD_BASE} min-h-8 px-2.5 py-1`;

const BADGE_TONES: Record<BadgeTone, string> = {
  neutral: "bg-hover text-secondary",
  accent: "bg-accent/12 text-accent",
  success: "bg-success/12 text-success",
  danger: "bg-danger/12 text-danger",
};

export const badgeClasses = (tone: BadgeTone = "neutral") =>
  `inline-flex items-center whitespace-nowrap rounded-full px-2 py-0.5 text-caption font-medium ${BADGE_TONES[tone]}`;

const ALERT_TONES: Record<AlertTone, string> = {
  info: "border-line-strong text-primary",
  success: "border-success text-success",
  danger: "border-danger text-danger",
};

export const alertClasses = (tone: AlertTone = "info") =>
  `rounded-control border bg-surface px-3 py-2 text-sm ${ALERT_TONES[tone]}`;

export const panelClasses =
  "rounded-panel border border-line bg-surface p-4 text-primary";

export const tableScrollClasses =
  "relative overflow-x-auto rounded-panel border border-line bg-surface";
