import Image from "next/image";

export function BrandMark({ className = "", size = 36 }: { className?: string; size?: number }) {
  return <Image
    src="/fridaygate-icon.svg"
    alt=""
    aria-hidden="true"
    width={size}
    height={size}
    className={`shrink-0 ${className}`}
  />;
}
