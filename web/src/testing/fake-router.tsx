// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { AppRouterContext, type AppRouterInstance } from "next/dist/shared/lib/app-router-context.shared-runtime";
import type { ReactNode } from "react";

/** In-memory router of Next.js that keeps each address pushed or replaced, the first one first. */
export class FakeRouter implements AppRouterInstance {
  readonly bfcacheId = "0";
  readonly addresses: string[] = [];

  readonly push = (address: string): void => void this.addresses.push(address);

  readonly replace = this.push;

  back(): void {}

  forward(): void {}

  refresh(): void {}

  prefetch(): void {}
}

/** `children` inside an application routed by `router`. */
export function Routed({ router, children }: { readonly router: FakeRouter; readonly children: ReactNode }) {
  return <AppRouterContext value={router}>{children}</AppRouterContext>;
}
