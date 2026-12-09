// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ReactNode } from "react";
import { Breadcrumb, type Crumb } from "../ui/breadcrumb";

/** The frame of a catalog screen: the trail to it, when it has one, its title and its content. */
export function CatalogPage({
  title,
  trail,
  children,
}: {
  readonly title: string;
  readonly trail?: readonly Crumb[];
  readonly children: ReactNode;
}) {
  return (
    <div className="grid gap-6">
      {trail === undefined ? null : <Breadcrumb trail={trail} current={title} />}
      <h1 className="font-display text-3xl font-bold">{title}</h1>
      {children}
    </div>
  );
}
