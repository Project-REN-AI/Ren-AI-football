// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { notFound } from "next/navigation";
import type { ReactNode } from "react";
import { PAGE_SIZE } from "../../catalog/catalog";
import { pageCount, pageNumber, type PageRequest, pageRequest } from "../../domain/pagination";
import { Breadcrumb, type Crumb } from "../ui/breadcrumb";
import { Pager } from "../ui/pager";

export type SearchParams = Promise<Record<string, string | string[] | undefined>>;

export const COMPETITIONS_CRUMB: Crumb = { label: "Competições", href: "/competitions" };

/** The page of the listing the `page` search parameter asks for, counted from 1, and the PageRequest that reads it. */
export async function requestedPage(searchParams: SearchParams): Promise<{ number: number; request: PageRequest }> {
  const number = pageNumber((await searchParams)["page"]);
  return { number, request: pageRequest(number, PAGE_SIZE) };
}

/**
 * The Pager of a listing of `total` items open at page `page`, linking by `href`. A page past the last one is not
 * found: it throws the `notFound` of Next.js.
 */
export function listingPager(page: number, total: number, href: (page: number) => string): ReactNode {
  const pages = pageCount(total, PAGE_SIZE);
  if (page > pages) notFound();
  return <Pager page={page} pages={pages} href={href} />;
}

/** A part of a catalog screen, named by its heading. */
export function CatalogSection({ title, children }: { readonly title: string; readonly children: ReactNode }) {
  return (
    <section aria-label={title} className="grid gap-3">
      <h2 className="font-display text-xl font-bold">{title}</h2>
      {children}
    </section>
  );
}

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
