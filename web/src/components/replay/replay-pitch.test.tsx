// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import type { MatchEvent } from "../../domain/match-event";
import { LIVE_BODIES } from "../../live/live-body";
import { carry, framePlayer, freezeFrame, goal, matchEvent, pass } from "../../testing/live-fixtures";
import { ReplayPitch } from "./replay-pitch";

const TEAMS = { HOME: "Aurora", AWAY: "Boreal" };
const FRAME = freezeFrame(
  [
    framePlayer(100, 30, { actor: true }),
    framePlayer(90, 20),
    framePlayer(119, 41, { teammate: false, keeper: true }),
    framePlayer(110, 35, { teammate: false }),
  ],
  [
    { x: 80, y: 10 },
    { x: 118, y: 5 },
    { x: 120, y: 70 },
  ],
);

afterEach(cleanup);

function read(body: unknown): MatchEvent {
  const event = LIVE_BODIES.MatchEvent(body);
  if (event === null) throw new Error("not a MatchEvent");
  return event;
}

function drawn(...bodies: unknown[]): void {
  render(<ReplayPitch events={bodies.map(read)} teams={TEAMS} playersNeverShown={false} />);
}

function pitch(): HTMLElement {
  return screen.getByRole("img", { name: "Campo" });
}

function marks(title: string | RegExp): Element[] {
  return [...pitch().querySelectorAll("title")]
    .filter(({ textContent }) => (typeof title === "string" ? textContent === title : title.test(textContent)))
    .map((element) => element.parentElement)
    .filter((element) => element !== null);
}

function points(title: string | RegExp): (string | null)[] {
  return marks(title).map((mark) => mark.getAttribute("transform"));
}

function line(): (string | null)[][] {
  return marks("Trajeto do evento atual").map((mark) =>
    ["x1", "y1", "x2", "y2"].map((name) => mark.getAttribute(name)),
  );
}

function shapes(title: string): string[] {
  return marks(title).map((mark) => {
    const shape = mark.querySelector("circle, polygon");
    return `${shape?.tagName.toLowerCase()} ${shape?.getAttribute("class")}`;
  });
}

function description(): string {
  const described = pitch().getAttribute("aria-describedby");
  return document.getElementById(described ?? "")?.textContent ?? "";
}

describe("ReplayPitch, on the current event", () => {
  it.each([
    ["HOME", "translate(30 10)", "translate(50 25)", ["30", "10", "50", "25"]],
    ["AWAY", "translate(90 70)", "translate(70 55)", ["90", "70", "70", "55"]],
  ])("draws where %s starts and ends it", (team, start, end, path) => {
    drawn(pass(1, { team, location: { x: 30, y: 10 }, endLocation: { x: 50, y: 25 } }));

    expect(points("Evento atual")).toEqual([start]);
    expect(points("Fim do evento atual")).toEqual([end]);
    expect(line()).toEqual([path]);
    expect(points(/time/)).toEqual([]);
    expect(marks("Área visível")).toEqual([]);
  });

  it("draws no end for one that has none", () => {
    drawn(matchEvent(1, { type: "PRESSURE", player: { name: "Nina Prado" }, location: { x: 30, y: 10 } }));

    expect(points("Evento atual")).toEqual(["translate(30 10)"]);
    expect(points("Fim do evento atual")).toEqual([]);
    expect(line()).toEqual([]);
  });

  it("draws the end of a shot at the goal, on the edge of the pitch, inside the drawing", () => {
    drawn(goal(1, { team: "AWAY", location: { x: 0, y: 80 } }));

    expect(points("Evento atual")).toEqual(["translate(120 0)"]);
    expect(points("Fim do evento atual")).toEqual(["translate(0 42)"]);
    expect(pitch().getAttribute("viewBox")).toBe("-5 -5 130 90");
  });

  it("draws an own goal at the goal of the Team that scored it", () => {
    const own = { type: "OWN_GOAL_AGAINST", player: { name: "Caio Telles" }, location: { x: 3, y: 38 } };

    drawn(matchEvent(1, { ...own, team: "AWAY" }));

    expect(points("Evento atual")).toEqual(["translate(117 42)"]);
    expect(description()).toBe("Gol contra de Caio Telles (Boreal), no campo de defesa, pelo centro");
  });

  it("draws the penalty shootout with each Team at the goal it attacks", () => {
    drawn(goal(1, { period: 5 }), goal(2, { period: 5, team: "AWAY" }));

    expect(points("Evento anterior")).toEqual(["translate(108 40)"]);
    expect(points("Evento atual")).toEqual(["translate(12 40)"]);
    expect(description()).toBe("Pênalti convertido por Lia Duarte (Boreal), no ataque, pelo centro");
  });

  it("never takes an earlier event for one without a location", () => {
    drawn(pass(1), matchEvent(2, { type: "PERIOD_END" }));

    expect(points("Evento atual")).toEqual([]);
    expect(points("Evento anterior")).toEqual(["translate(60 40)"]);
    expect(description()).toBe("Fim do 1º tempo, sem posição no campo");
  });
});

describe("ReplayPitch, on the earlier events", () => {
  it("draws each where it started, by the shape of its Team, hollow", () => {
    drawn(pass(1, { location: { x: 30, y: 10 } }), carry(2, { team: "AWAY", location: { x: 30, y: 10 } }), pass(3));

    expect(points("Evento anterior")).toEqual(["translate(30 10)", "translate(90 70)"]);
    expect(shapes("Evento anterior")).toEqual(["circle fill-none stroke-chart-3", "polygon fill-none stroke-chart-4"]);
    expect(shapes("Evento atual")).toEqual(["circle fill-chart-3"]);
  });
});

describe("ReplayPitch, on the freeze frame", () => {
  it.each([
    {
      team: "HOME",
      actor: ["Jogador do time Aurora, quem age", "translate(100 30)"],
      teammate: ["Jogador do time Aurora", "translate(90 20)"],
      keeper: ["Goleiro do time Boreal", "translate(119 41)"],
      opponent: ["Jogador do time Boreal", "translate(110 35)"],
      area: "80,10 118,5 120,70",
    },
    {
      team: "AWAY",
      actor: ["Jogador do time Boreal, quem age", "translate(20 50)"],
      teammate: ["Jogador do time Boreal", "translate(30 60)"],
      keeper: ["Goleiro do time Aurora", "translate(1 39)"],
      opponent: ["Jogador do time Aurora", "translate(10 45)"],
      area: "40,70 2,75 0,10",
    },
  ])("draws every player and the visible area of an event of $team", ({ team, area, ...players }) => {
    drawn(goal(1, { team, ...FRAME }));

    for (const [title = "", point] of Object.values(players)) expect(points(title)).toEqual([point]);
    expect(marks("Área visível").map((mark) => mark.getAttribute("points"))).toEqual([area]);
    expect(marks("Área visível")[0]?.getAttribute("class")).toContain("fill-none");
  });

  it("tells the Teams apart by shape and color, whichever acts", () => {
    drawn(goal(1, { team: "AWAY", ...FRAME }));

    expect(shapes("Jogador do time Aurora")).toEqual(["circle fill-chart-3"]);
    expect(shapes("Jogador do time Boreal")).toEqual(["polygon fill-chart-4"]);
  });

  it("marks who acts and the goalkeeper with one more shape than the others", () => {
    drawn(goal(1, FRAME));
    const shapesOf = (title: string) => marks(title)[0]?.querySelectorAll("circle, polygon").length;

    expect(shapesOf("Jogador do time Aurora")).toBe(1);
    expect(shapesOf("Jogador do time Aurora, quem age")).toBe(2);
    expect(shapesOf("Goleiro do time Boreal")).toBe(2);
  });

  it("draws none of an earlier event", () => {
    drawn(goal(1, FRAME), pass(2));

    expect(points(/time/)).toEqual([]);
    expect(marks("Área visível")).toEqual([]);
    expect(description()).not.toContain("Quadro 360");
  });

  it("draws it for an event without a location", () => {
    drawn(matchEvent(1, { type: "REFEREE_BALL_DROP", ...FRAME }));

    expect(points("Evento atual")).toEqual([]);
    expect(points(/time/)).toHaveLength(4);
  });

  it("draws no visible area of fewer than 3 corners", () => {
    drawn(
      goal(
        1,
        freezeFrame(
          [framePlayer(90, 20)],
          [
            { x: 1, y: 2 },
            { x: 3, y: 4 },
          ],
        ),
      ),
    );

    expect(marks("Área visível")).toEqual([]);
    expect(points("Jogador do time Aurora")).toEqual(["translate(90 20)"]);
  });
});

describe("ReplayPitch, when no event ever shows the players", () => {
  it("says so in a live region that was there before, with or without events", () => {
    const { rerender } = render(<ReplayPitch events={[]} teams={TEAMS} playersNeverShown={false} />);
    const region = within(screen.getByRole("region", { name: "Campo" })).getByRole("status", {
      name: "Aviso do campo",
    });
    const before = region.textContent;

    rerender(<ReplayPitch events={[]} teams={TEAMS} playersNeverShown />);
    const withoutEvents = region.textContent;
    rerender(<ReplayPitch events={[read(pass(1))]} teams={TEAMS} playersNeverShown />);

    expect(before).toBe("");
    expect(withoutEvents).toBe("A posição dos jogadores não está disponível nesta Partida.");
    expect(region.textContent).toBe(withoutEvents);
    expect(screen.getByRole("status", { name: "Aviso do campo" })).toBe(region);
  });
});

describe("ReplayPitch, in text", () => {
  it("describes the drawing by the visible text of the current event, outside any live region", () => {
    drawn(pass(1), goal(2, FRAME));

    expect(description()).toBe(
      "Gol de Lia Duarte (Aurora), no ataque, pelo centro" +
        "Quadro 360: Aurora com 2 jogadores e Boreal com 2 jogadores na imagem",
    );
    const text = screen.getByText("Gol de Lia Duarte (Aurora), no ataque, pelo centro");
    expect(text.closest("[role=status], [role=log], [role=alert], output, [aria-live]")).toBeNull();
  });

  it("names the Teams and where each attacks", () => {
    drawn(pass(1));

    const legend = screen.getByRole("list", { name: "Legenda do campo" });
    expect(
      within(legend)
        .getAllByRole("listitem")
        .map((item) => item.textContent),
    ).toEqual(["Aurora ataca para a direita", "Boreal ataca para a esquerda"]);
    expect(
      [...legend.querySelectorAll("circle, polygon")].map(
        (shape) => `${shape.tagName.toLowerCase()} ${shape.getAttribute("class")}`,
      ),
    ).toEqual(["circle fill-chart-3", "polygon fill-chart-4"]);
  });

  it("shows the pitch and says there is no event yet", () => {
    drawn();

    expect(within(screen.getByRole("region", { name: "Campo" })).getByText("Nenhum evento ainda.")).toBeDefined();
    expect(description()).toBe("Nenhum evento ainda.");
    expect(marks(/./)).toEqual([]);
  });
});
