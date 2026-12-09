// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ComponentProps } from "react";
import { cn } from "../../lib/cn";

/**
 * A table with dividers and a flat header, named by its caption. On narrow screens it scrolls sideways and keeps the
 * first column in place.
 */
export function Table({
  caption,
  className,
  children,
  ...props
}: ComponentProps<"table"> & { readonly caption: string }) {
  return (
    <div className="w-full overflow-x-auto">
      <table className={cn("w-full border-collapse text-sm", className)} {...props}>
        <caption className="sr-only">{caption}</caption>
        {children}
      </table>
    </div>
  );
}

export function TableHead({ className, ...props }: ComponentProps<"thead">) {
  return <thead className={cn("border-b text-left text-xs text-muted-foreground", className)} {...props} />;
}

export function TableBody({ className, ...props }: ComponentProps<"tbody">) {
  return <tbody className={cn("divide-y", className)} {...props} />;
}

export function TableRow({ className, ...props }: ComponentProps<"tr">) {
  return <tr className={cn("h-row hover:bg-accent", className)} {...props} />;
}

const FIRST_COLUMN = "first:sticky first:left-0 first:bg-background";

export function TableHeader({ className, ...props }: ComponentProps<"th">) {
  return <th scope="col" className={cn("px-3 py-2 font-semibold", FIRST_COLUMN, className)} {...props} />;
}

export function TableCell({ className, ...props }: ComponentProps<"td">) {
  return <td className={cn("px-3 py-2", FIRST_COLUMN, className)} {...props} />;
}
