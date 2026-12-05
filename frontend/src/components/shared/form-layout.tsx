import type { ReactNode } from "react";

export function FormPanel({ children }: { children: ReactNode }) {
  return (
    <div className="flex max-w-4xl flex-col divide-y divide-line rounded-panel border border-line bg-surface">
      {children}
    </div>
  );
}

export function FormSection({
  title,
  description,
  children,
}: {
  title: string;
  description?: string;
  children: ReactNode;
}) {
  const headingId = `form-section-${title.toLowerCase().replace(/[^a-z0-9]+/g, "-")}`;
  return (
    <fieldset aria-labelledby={headingId} className="min-w-0 p-4 sm:p-6">
      <div className="grid gap-4 lg:grid-cols-[13rem_minmax(0,1fr)] lg:gap-8">
        <div className="flex flex-col gap-1">
          <h2 id={headingId} className="text-lg font-medium text-primary">
            {title}
          </h2>
          {description && (
            <p className="text-sm text-secondary">{description}</p>
          )}
        </div>
        <div className="flex min-w-0 flex-col gap-4">{children}</div>
      </div>
    </fieldset>
  );
}

export function FormFooter({
  alert,
  children,
}: {
  alert?: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="flex flex-col gap-3 rounded-b-panel bg-app/60 px-4 py-3 sm:flex-row sm:items-center sm:px-6">
      <div className="min-w-0 flex-1">{alert}</div>
      <div className="flex flex-wrap items-center gap-2 sm:justify-end">
        {children}
      </div>
    </div>
  );
}
