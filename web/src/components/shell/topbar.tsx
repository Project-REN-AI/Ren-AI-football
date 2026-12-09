// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

"use client";

import { Bell, Menu, Search, UserRound } from "lucide-react";
import { useEffect, useRef } from "react";
import { Button } from "../ui/button";
import { ICON_STROKE } from "../ui/icon";
import { Input } from "../ui/input";
import { SIDEBAR_ID } from "./sidebar";

/** Whether the key press is the search shortcut: K with ⌘ on Apple keyboards or Ctrl elsewhere. */
export function isSearchShortcut({ key, metaKey, ctrlKey }: Pick<KeyboardEvent, "key" | "metaKey" | "ctrlKey">) {
  return key.toLowerCase() === "k" && (metaKey || ctrlKey);
}

/**
 * The top bar: the menu button for narrow screens, the search field (focused by ⌘K / Ctrl K), notifications and the
 * account.
 */
export function Topbar({ menuOpen, onToggleMenu }: { readonly menuOpen: boolean; readonly onToggleMenu: () => void }) {
  const search = useRef<HTMLInputElement>(null);

  useEffect(() => {
    function focusSearch(event: KeyboardEvent) {
      if (!isSearchShortcut(event)) return;
      event.preventDefault();
      search.current?.focus();
    }
    document.addEventListener("keydown", focusSearch);
    return () => document.removeEventListener("keydown", focusSearch);
  }, []);

  return (
    <header className="flex h-14 items-center gap-2 border-b bg-background px-4">
      <Button
        variant="ghost"
        size="icon"
        className="lg:hidden"
        aria-label="Menu"
        aria-controls={SIDEBAR_ID}
        aria-expanded={menuOpen}
        onClick={onToggleMenu}
      >
        <Menu aria-hidden="true" strokeWidth={ICON_STROKE} />
      </Button>
      <search className="relative w-full max-w-md">
        <Search
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 left-3 size-5 -translate-y-1/2 text-muted-foreground"
          strokeWidth={ICON_STROKE}
        />
        <Input
          ref={search}
          type="search"
          aria-label="Buscar"
          aria-keyshortcuts="Meta+K Control+K"
          placeholder="Buscar partidas e jogadores"
          className="pl-10 sm:pr-12"
        />
        <kbd
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 right-3 hidden -translate-y-1/2 border sm:block px-1 font-mono text-xs text-muted-foreground"
        >
          ⌘K
        </kbd>
      </search>
      <div className="ml-auto flex items-center gap-1">
        <Button variant="ghost" size="icon" aria-label="Notificações">
          <Bell aria-hidden="true" strokeWidth={ICON_STROKE} />
        </Button>
        <Button variant="ghost" size="icon" aria-label="Conta">
          <UserRound aria-hidden="true" strokeWidth={ICON_STROKE} />
        </Button>
      </div>
    </header>
  );
}
