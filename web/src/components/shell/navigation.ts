// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { House, type LucideIcon, Trophy } from "lucide-react";

export interface NavigationItem {
  readonly href: string;
  readonly label: string;
  readonly icon: LucideIcon;
}

/** The sidebar entries, in order. Each domain adds its screen here when it ships one. */
export const NAVIGATION: readonly NavigationItem[] = [
  { href: "/", label: "Início", icon: House },
  { href: "/competitions", label: "Competições", icon: Trophy },
];

/** Whether the item is the page at pathname: the root only matches itself, other items also match their subpages. */
export function isCurrent(href: string, pathname: string | null): boolean {
  if (pathname === null) return false;
  if (href === "/") return pathname === "/";
  return pathname === href || pathname.startsWith(`${href}/`);
}
