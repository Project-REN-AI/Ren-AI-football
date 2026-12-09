// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { Avatar as AvatarPrimitive } from "radix-ui";
import { cn } from "../../lib/cn";

/** The initials of a person's name: the first letter of the first and of the last word, upper-cased. */
export function initialsOf(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean);
  const first = words.at(0)?.at(0) ?? "";
  const last = words.length > 1 ? (words.at(-1)?.at(0) ?? "") : "";
  return `${first}${last}`.toLocaleUpperCase("pt-BR");
}

/**
 * A square avatar showing the picture when it loads and the initials of the name otherwise. It is decorative: the
 * name it stands for must be text or the accessible name of the control around it.
 */
export function Avatar({
  name,
  src,
  className,
}: {
  readonly name: string;
  readonly src?: string;
  readonly className?: string;
}) {
  return (
    <AvatarPrimitive.Root aria-hidden="true" className={cn("relative flex size-8 shrink-0 overflow-hidden", className)}>
      {src === undefined ? null : <AvatarPrimitive.Image src={src} alt="" className="size-full object-cover" />}
      <AvatarPrimitive.Fallback className="flex size-full items-center justify-center bg-muted text-xs font-semibold text-muted-foreground">
        {initialsOf(name)}
      </AvatarPrimitive.Fallback>
    </AvatarPrimitive.Root>
  );
}
