// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { Switch as SwitchPrimitive } from "radix-ui";
import type { ComponentProps } from "react";
import { cn } from "../../lib/cn";

/** A square switch, on in the highlight color. */
export function Switch({ className, ...props }: ComponentProps<typeof SwitchPrimitive.Root>) {
  return (
    <SwitchPrimitive.Root
      className={cn(
        "group peer inline-flex h-6 w-11 shrink-0 items-center border border-input bg-muted p-0.5 disabled:cursor-not-allowed disabled:opacity-50 aria-checked:border-highlight aria-checked:bg-highlight",
        className,
      )}
      {...props}
    >
      <SwitchPrimitive.Thumb className="size-4.5 bg-foreground transition-transform group-aria-checked:translate-x-5 group-aria-checked:bg-highlight-foreground motion-reduce:transition-none" />
    </SwitchPrimitive.Root>
  );
}
