// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cva, type VariantProps } from "class-variance-authority";
import { Trash2 } from "lucide-react";
import { Slot } from "radix-ui";
import type { ComponentProps } from "react";
import { cn } from "../../lib/cn";
import { ICON_STROKE } from "./icon";

const buttonVariants = cva(
  "inline-flex shrink-0 items-center justify-center gap-2 text-sm font-semibold whitespace-nowrap disabled:pointer-events-none disabled:opacity-50 aria-disabled:cursor-not-allowed aria-disabled:opacity-50 [&_svg]:size-5 [&_svg]:shrink-0",
  {
    variants: {
      variant: {
        default: "bg-primary text-primary-foreground hover:bg-primary/90",
        secondary: "bg-secondary text-secondary-foreground hover:bg-secondary/80",
        outline: "border border-input bg-background hover:bg-accent hover:text-accent-foreground",
        ghost: "hover:bg-accent hover:text-accent-foreground",
        link: "text-primary underline-offset-4 hover:underline",
      },
      size: {
        default: "h-control px-4",
        icon: "size-control",
      },
    },
    defaultVariants: { variant: "default", size: "default" },
  },
);

type ButtonProps = ComponentProps<"button"> & VariantProps<typeof buttonVariants> & { readonly asChild?: boolean };

/** A flat button in the design-system variants; with asChild it styles its single child (a link, for example). */
export function Button({ className, variant, size, asChild = false, ...props }: ButtonProps) {
  const Component = asChild ? Slot.Root : "button";
  return <Component className={cn(buttonVariants({ variant, size }), className)} {...props} />;
}

/**
 * The destructive button: always the trash icon followed by a visible label, so the action never relies on the
 * error color alone.
 */
export function DestructiveButton({
  className,
  children,
  ...props
}: Omit<ComponentProps<"button">, "children"> & { readonly children: string }) {
  return (
    <button
      className={cn(buttonVariants(), "bg-destructive text-destructive-foreground hover:bg-destructive/90", className)}
      {...props}
    >
      <Trash2 aria-hidden="true" strokeWidth={ICON_STROKE} />
      {children}
    </button>
  );
}
