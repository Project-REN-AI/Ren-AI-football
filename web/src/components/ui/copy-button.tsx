// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

"use client";

import { Check, Copy } from "lucide-react";
import { useState } from "react";
import { Button } from "./button";
import { ICON_STROKE } from "./icon";

/** Copies `text` to the clipboard and says so in its own label once it has. */
export function CopyButton({ text, label }: { readonly text: string; readonly label: string }) {
  const [copied, setCopied] = useState(false);
  const Icon = copied ? Check : Copy;
  return (
    <Button
      type="button"
      variant="outline"
      onClick={() => {
        void navigator.clipboard.writeText(text).then(() => setCopied(true));
      }}
    >
      <Icon aria-hidden="true" strokeWidth={ICON_STROKE} />
      {copied ? "Copiado" : label}
    </Button>
  );
}
