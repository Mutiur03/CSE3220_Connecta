function Mask({
  src,
  className,
  label,
}: {
  src: string;
  className: string;
  label?: string;
}) {
  const mask = `url(${src}) center / contain no-repeat`;
  return (
    <span
      role={label ? "img" : undefined}
      aria-label={label}
      aria-hidden={label ? undefined : true}
      className={`inline-block shrink-0 bg-primary ${className}`}
      style={{ mask, WebkitMask: mask }}
    />
  );
}

export default function BrandMark({
  className = "size-7",
}: {
  className?: string;
}) {
  return <Mask src="/brand/mark.png" className={className} />;
}

export function BrandLogo({ className = "h-14" }: { className?: string }) {
  return (
    <Mask
      src="/brand/logo.png"
      label="Connecta"
      className={`aspect-[1958/548] ${className}`}
    />
  );
}
