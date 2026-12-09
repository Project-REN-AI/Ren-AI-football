// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { GeistSans } from "geist/font/sans";
import localFont from "next/font/local";

const archivo = localFont({
  src: "../../node_modules/@fontsource-variable/archivo/files/archivo-latin-wght-normal.woff2",
  variable: "--font-archivo",
  weight: "100 900",
  adjustFontFallback: false,
});

const archivoLatinExt = localFont({
  src: "../../node_modules/@fontsource-variable/archivo/files/archivo-latin-ext-wght-normal.woff2",
  variable: "--font-archivo-latin-ext",
  weight: "100 900",
});

const jetbrainsMono = localFont({
  src: "../../node_modules/@fontsource-variable/jetbrains-mono/files/jetbrains-mono-latin-wght-normal.woff2",
  variable: "--font-jetbrains-mono",
  weight: "100 800",
});

/** Class names that expose the --font-* variables the design tokens read. See ADR-0018. */
export const FONT_VARIABLES = `${GeistSans.variable} ${archivo.variable} ${archivoLatinExt.variable} ${jetbrainsMono.variable}`;
