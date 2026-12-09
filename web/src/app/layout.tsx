// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Metadata } from "next";
import type { ReactNode } from "react";
import { PRODUCT_NAME } from "../brand/logo";
import { AppShell } from "../components/shell/app-shell";
import { FONT_VARIABLES } from "./fonts";
import "./globals.css";

export const metadata: Metadata = {
  title: PRODUCT_NAME,
};

export default function RootLayout({ children }: Readonly<{ children: ReactNode }>) {
  return (
    <html lang="pt-BR" className={FONT_VARIABLES}>
      <body className="bg-background font-sans text-base text-foreground antialiased">
        <AppShell>{children}</AppShell>
      </body>
    </html>
  );
}
