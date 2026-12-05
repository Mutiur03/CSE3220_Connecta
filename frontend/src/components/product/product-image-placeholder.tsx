import { ImageIcon } from "../shared/icons";

type Size = "sm" | "lg";

const SIZE_CLASSES: Record<Size, string> = {
  sm: "size-10 rounded-control",
  lg: "size-24 rounded-panel",
};

export default function ProductImagePlaceholder({
  size = "sm",
}: {
  size?: Size;
}) {
  return (
    <span
      role="img"
      aria-label="No image"
      className={`flex shrink-0 items-center justify-center border border-line bg-app text-secondary ${SIZE_CLASSES[size]}`}
    >
      <ImageIcon />
    </span>
  );
}
