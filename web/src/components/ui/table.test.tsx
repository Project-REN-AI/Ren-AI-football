// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "./table";

afterEach(cleanup);

describe("Table", () => {
  it("is named by its caption and heads its columns", () => {
    render(
      <Table caption="Partidas">
        <TableHead>
          <TableRow>
            <TableHeader>Data e hora</TableHeader>
            <TableHeader>Estado</TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          <TableRow>
            <TableCell>15/08/2025 16:00</TableCell>
            <TableCell>Encerrada</TableCell>
          </TableRow>
        </TableBody>
      </Table>,
    );

    const table = screen.getByRole("table", { name: "Partidas" });
    expect(
      within(table)
        .getAllByRole("columnheader")
        .map((header) => header.textContent),
    ).toEqual(["Data e hora", "Estado"]);
    expect(
      within(table)
        .getAllByRole("cell")
        .map((cell) => cell.textContent),
    ).toEqual(["15/08/2025 16:00", "Encerrada"]);
  });
});
