// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ComponentProps } from "react";
import { cn } from "../../lib/cn";

/** A bordered text field, as tall as every other control; aria-invalid paints the border in the error color. */
export function Input({ className, type = "text", ...props }: ComponentProps<"input">) {
  return (
    <input
      type={type}
      className={cn(
        "h-control w-full min-w-0 border border-input bg-background px-3 text-sm text-foreground placeholder:text-muted-foreground disabled:cursor-not-allowed disabled:opacity-50 aria-invalid:border-destructive",
        className,
      )}
      {...props}
    />
  );
}
