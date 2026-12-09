// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { CopyButton } from "./copy-button";

afterEach(cleanup);

describe("CopyButton", () => {
  it("copies its text to the clipboard and says it did", async () => {
    render(<CopyButton text="4bf92f3577b34da6a3ce929d0e0e4736" label="Copiar identificador" />);

    fireEvent.click(screen.getByRole("button", { name: "Copiar identificador" }));

    expect(await screen.findByRole("button", { name: "Copiado" })).toBeDefined();
    expect(await navigator.clipboard.readText()).toBe("4bf92f3577b34da6a3ce929d0e0e4736");
  });
});
