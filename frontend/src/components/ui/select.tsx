import type { SelectHTMLAttributes } from "react";
import { fieldClasses, fieldSmClasses } from "./classes";

export function Select({
  controlSize = "md",
  className,
  ...props
}: SelectHTMLAttributes<HTMLSelectElement> & {
  controlSize?: "md" | "sm";
}) {
  return (
    <select
      className={[
        "select",
        controlSize === "sm" ? fieldSmClasses : fieldClasses,
        className,
      ]
        .filter(Boolean)
        .join(" ")}
      {...props}
    />
  );
}
