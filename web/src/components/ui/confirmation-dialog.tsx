// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { AlertDialog } from "radix-ui";
import { type MouseEvent, type ReactElement, useRef } from "react";
import { Button, DestructiveButton } from "./button";

const READING_TIME_MILLISECONDS = 1000;

interface ConfirmationDialogProps {
  readonly open: boolean;
  readonly onOpenChange: (open: boolean) => void;
  readonly title: string;
  readonly description: string;
  readonly confirm: string;
  readonly onConfirm: () => void;
  readonly children: ReactElement;
}

/**
 * Asks before the destructive action `onConfirm`, with the focus first on cancel. The caller owns `open`: every button
 * and Esc only ask for a change by `onOpenChange`. Its child is the button that asks to open it and gets the focus back
 * on close, so an unavailable one is `aria-disabled`, never `disabled`. A pointer confirms only from one second
 * after it opens, so that a double click on that button does not; the keyboard confirms at once.
 */
export function ConfirmationDialog({
  open,
  onOpenChange,
  title,
  description,
  confirm,
  onConfirm,
  children,
}: ConfirmationDialogProps) {
  const openedAt = useRef(0);

  function confirmOnceRead(event: MouseEvent): void {
    const byPointer = event.detail > 0;
    if (byPointer && event.timeStamp - openedAt.current < READING_TIME_MILLISECONDS) event.preventDefault();
    else onConfirm();
  }

  return (
    <AlertDialog.Root open={open} onOpenChange={onOpenChange}>
      <AlertDialog.Trigger asChild>{children}</AlertDialog.Trigger>
      <AlertDialog.Portal>
        <AlertDialog.Overlay className="fixed inset-0 z-50 bg-background/80" />
        <AlertDialog.Content
          onOpenAutoFocus={() => {
            openedAt.current = performance.now();
          }}
          className="fixed inset-4 z-50 m-auto grid h-fit max-h-11/12 max-w-md gap-4 overflow-y-auto border bg-popover p-6 text-popover-foreground shadow-md"
        >
          <AlertDialog.Title className="font-display text-xl font-bold">{title}</AlertDialog.Title>
          <AlertDialog.Description className="text-sm">{description}</AlertDialog.Description>
          <div className="flex flex-wrap justify-end gap-2">
            <AlertDialog.Cancel asChild>
              <Button variant="outline">Cancelar</Button>
            </AlertDialog.Cancel>
            <AlertDialog.Action asChild onClick={confirmOnceRead}>
              <DestructiveButton>{confirm}</DestructiveButton>
            </AlertDialog.Action>
          </div>
        </AlertDialog.Content>
      </AlertDialog.Portal>
    </AlertDialog.Root>
  );
}
