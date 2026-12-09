// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { Check } from "lucide-react";
import { Checkbox as CheckboxPrimitive } from "radix-ui";
import type { ComponentProps } from "react";
import { cn } from "../../lib/cn";
import { ICON_STROKE } from "./icon";

/** A square checkbox, checked in the highlight color with a black mark. */
export function Checkbox({ className, ...props }: ComponentProps<typeof CheckboxPrimitive.Root>) {
  return (
    <CheckboxPrimitive.Root
      className={cn(
        "peer size-5 shrink-0 border border-input bg-background disabled:cursor-not-allowed disabled:opacity-50 aria-checked:border-highlight aria-checked:bg-highlight aria-checked:text-highlight-foreground",
        className,
      )}
      {...props}
    >
      <CheckboxPrimitive.Indicator className="grid place-content-center">
        <Check aria-hidden="true" className="size-4" strokeWidth={ICON_STROKE + 1} />
      </CheckboxPrimitive.Indicator>
    </CheckboxPrimitive.Root>
  );
}
