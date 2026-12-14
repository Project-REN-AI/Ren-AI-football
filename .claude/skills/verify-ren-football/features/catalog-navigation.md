# Navegação do catálogo

O torcedor parte das Competições, abre uma Competição, escolhe uma Temporada, vê as Partidas e os Times dela, abre uma Partida e segue um Time, que lista os nomes anteriores, as temporadas em que jogou e o Elenco, e abre um Jogador, que lista os Elencos dele com links para o Time e a Temporada.

## Sub-features

- `nav-competitions` lista as Competições pela navegação "Principal".
- `nav-competition` abre a Competição e lista as Temporadas.
- `nav-season` mostra título "<Competição> <Temporada>", "Atualizado em", tabela "Partidas" e tabela "Times".
- `nav-match` mostra a Partida: mandante, visitante, data (horário de Brasília), estado e resultado.
- `nav-team` mostra o Time, a lista "Nomes anteriores" e a tabela "Temporadas", que volta para uma Temporada.
- `nav-player` mostra o Jogador: definições de nascimento e nacionalidade e a tabela "Elencos", com links para a Temporada e para o Time naquela Temporada.
- `nav-breadcrumb` trilha "Trilha" em cada página.
- `nav-attribution` rodapé com "Football data provided by the Football-Data.org API".

## How to get to it (user POV)

- Link "Competições" na navegação "Principal" (barra lateral).
- Links dentro das tabelas e da trilha.
- Link direto (`/competitions/<id>`, `/seasons/<id>`, `/matches/<id>`, `/teams/<id>`, `/players/<id>`).

## Driving it with Playwright (scripts/control.sh + journey.mjs)

Preconditions: modo A de pé e `doctor` com 0 (os passos abaixo assumem os dados do stub).

- **Jornada canônica.** Rode `scripts/control.sh e2e`. Saída `1 passed` para `catalog-navigation.e2e.ts`.
- **Jornada com evidência.** Rode `node scripts/journey.mjs http://127.0.0.1:3100 <dir>`. Cada linha `ok NN-<passo>`; ARIA e PNG por passo.
- **Competições.** `navigation "Principal"` → link `Competições`. Heading nível 1 `Competições` e link `Premier League`.
- **Temporada.** Link `Premier League` → link `2025/26`. Heading `Premier League 2025/26`, texto `Atualizado em 09/12/2026 00:12`, tabela `Partidas` com 3 linhas de dados, tabela `Times` com `Arsenal` e `Chelsea FC`.
- **Partida.** Na tabela `Partidas`, link `15/08/2025 16:00`. Heading `Partida`; definições `Arsenal FC`, `Chelsea FC`, `15/08/2025 16:00 (horário de Brasília)`, `Encerrada`, `4 x 2`.
- **Time.** Link `Arsenal FC`. Heading `Arsenal`; lista `Nomes anteriores` com 2 itens; tabela `Temporadas` → link `2024/25` leva a `Premier League 2024/25`.
- **Jogador.** Na tabela `Elenco` do Time, link `Bukayo Saka`. Heading `Bukayo Saka`; tabela `Elencos` com 2 linhas de dados (`2025/26 Arsenal 7 Right Wing` e `2024/25 Arsenal — —`); link `Arsenal` leva a `/teams/<id>?season=<id>` e link `2025/26` a `/seasons/<id>`.
- **Prova.** ARIA de cada passo, screenshots e `stub.log` com `GET /seasons/<id>/matches`, `/teams/<id>`, `/players/<id>/squads` etc. respondidos `200`.

## Gotchas

- O e2e do repo afirma os dados exatos do stub; no modo B, com dados reais, ele falha por desenho. Use os passos acima trocando nomes pelos que existirem.
- O time aparece como `Arsenal` na Temporada e no heading, e `Arsenal FC` na Partida (nome vigente na data). Não é bug.
- `up` reaproveita `web/.next`; depois de mudar código, apague-o ou use `MODE=dev`.
- O texto da tabela de partidas junta as células sem espaço (`15/08/2025 16:00Arsenal FC...`) em `toHaveText`.
