# Shell e início

Toda página tem a barra lateral com a marca e a navegação "Principal", o cabeçalho com busca e botões, e o rodapé com atribuições. A página inicial mostra a marca e um placar.

## Sub-features

- `home-scoreboard` `output` com nome `Placar` mostrando o placar inicial.
- `shell-nav` navegação `Principal` com `Início` e `Competições`.
- `shell-header` `searchbox "Buscar"`, botões `Notificações` e `Conta` (ainda sem comportamento a provar).
- `shell-footer` `contentinfo` com "Dados de eventos: StatsBomb Open Data" e "Football data provided by the Football-Data.org API".

## How to get to it (user POV)

- Abrir `/`, ou o link `Ren Football`/`Início` de qualquer página.

## Driving it with Playwright (scripts/control.sh + journey.mjs)

Preconditions: modo A ou B de pé.

- **Início.** `page.goto("/")`. `getByRole("status", { name: "Placar" })` ou `output[aria-label=Placar]` visível com `0 x 0` ou formato equivalente.
- **Navegação.** `getByRole("navigation", { name: "Principal" }).getByRole("link", { name: "Início" })` volta a `/`.
- **Rodapé.** `getByRole("contentinfo")` contém as duas atribuições.
- **Prova.** `01-home.aria.txt` e `01-home.png` do `journey.mjs`.

## Gotchas

- Busca, Notificações e Conta existem no shell mas não têm fluxo implementado; não relate como verificadas.
- A página inicial é estática (prerender) e não depende do catálogo: abrir `/` não prova que o catálogo está acessível.
