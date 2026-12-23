# Ren Football

Plataforma de inteligência para futebol.

O Ren Football reproduz partidas reais em tempo real a partir dos eventos de cada lance, calcula a chance de gol de cada chute (xG) com um modelo próprio, descobre o estilo de jogo de cada jogador sem rótulo nenhum, encontra jogadores parecidos e responde perguntas sobre partidas, jogadores e regras citando a fonte.

É um projeto de estudo e de portfólio. Cada tecnologia entra para resolver um problema concreto do sistema, e cada escolha fica registrada num ADR.

## O que ele faz

- **Partida ao vivo:** uma partida histórica é reproduzida lance a lance, com campo 2D, placar, estatísticas e narração em texto gerada por IA.
- **Perfil de jogador:** estatísticas, mapa de calor e o estilo de jogo descoberto por clusterização.
- **Jogadores parecidos:** busca por semelhança de estilo, com filtros de idade, liga e posição.
- **Assistente:** perguntas sobre jogos, jogadores e regras da IFAB, respondidas com citação das fontes; relatórios de scouting gerados por um agente.
- **Alertas:** notificação de gol do time seguido e webhooks.

## Como é construído

Microsserviços em Java (Spring Boot), Python (FastAPI), Go e TypeScript (Next.js), comunicando por REST, gRPC e eventos no Kafka. Cada tipo de dado fica no banco que serve a ele: PostgreSQL, Cassandra, MongoDB, Redis, Qdrant, OpenSearch e armazenamento de objetos compatível com S3.

Requisitos, glossário, decisões (ADRs) e specs ficam num repositório privado à parte. O código cita cada decisão como `ADR-NNNN`.

## Ambiente local

O [`compose.yaml`](./compose.yaml) da raiz sobe o ambiente local do Ren Football numa máquina de 16 GB (restrição C02 dos requisitos). Por enquanto ele tem o `otel-lgtm`, o backend local de traces, métricas e logs, o profile `examples` com os três serviços-exemplo e o profile `catalog` com o catálogo de futebol; como abrir o Grafana e a demonstração com os exemplos estão em [`docs/compose.md`](./docs/compose.md). A convenção abaixo vale para todo serviço, e o CI a verifica.

### Um profile por fluxo de trabalho

- Cada fluxo de trabalho (por exemplo, `ingest`, `live-match`, `assistant`) é um profile do Compose. Sobe-se só o fluxo do dia: `docker compose --profile <fluxo> up`.
- O serviço que todo fluxo usa fica sem `profiles` e sobe junto com qualquer profile. Ele conta no orçamento de todos.
- O serviço que só um fluxo usa declara `profiles: [<fluxo>]`. O que serve a mais de um fluxo lista cada um deles.
- O nome do profile é em inglês, em kebab-case.
- Um profile por vez. O orçamento é por profile; `--profile "*"` ou dois `--profile` juntos ficam fora dele.

### Orçamento de memória

- Todo serviço declara `mem_limit` (por exemplo, `512m`, `2g`). `0` conta como sem limite, como no Docker.
- Nenhum profile passa de 10 GB somando os seus serviços e os sem profile. Sobram ~6 GB para IDE, navegador e o próprio Docker.

### O que o CI verifica

- `docker compose config --quiet` valida a sintaxe sem subir container.
- `bun scripts/compose-budget/main.ts .` lê o que o próprio Compose resolve (`docker compose --profile "*" config`, com `compose.override.yaml`, interpolação e unidades), soma o `mem_limit` por profile e reprova serviço sem limite, profile acima de 10 GB e `image` baixada de registry sem `@sha256:` (a de serviço com `build` é só a tag local). O grupo `(no profile)` é o que `docker compose up` sobe sem `--profile`.

### Versão de runtime das imagens

`bun scripts/runtime-version/main.ts .` reprova, no CI e no pre-push, um `Dockerfile` cuja imagem de runtime sai da versão que o serviço declara (`.python-version`, `java.version` do `pom.xml`, `go` do `go.mod`, `engines.node` do `package.json`). Também reprova a entrada `docker` do `.github/dependabot.yml` que não ignora a subida dessa linha (minor do Python e do Go, major do Temurin e do Node). Trocar de versão de runtime é mudança do serviço, não bump de imagem.

## Hooks locais

Os hooks do git ficam versionados em [`.githooks/`](./.githooks/). Ative uma vez por clone, depois de `bun install`:

```sh
git config core.hooksPath .githooks
```

- **pre-commit:** `bun fmt --staged` formata só os arquivos em stage.
- **pre-push:** roda as checagens da C1 que só precisam do Bun, do uv, do JDK e do Go com golangci-lint: formatação, typecheck, lint e teste do workspace `scripts/` e de cada **Serviço Afetado** (os mesmos comandos do job `service` do `ci.yml` no PR), `check-comments` nas linhas adicionadas, a política de workflows, o orçamento do Compose e o registro de **Códigos de Problema**. Os **Serviços Afetados** saem da mesma detecção do CI (`scripts/affected-services`), contra a `develop` do remoto do push. Os checks rodam na árvore de trabalho, então faça push com ela limpa.

Ficam só no CI as checagens que dependem de ferramenta externa ou do PR: gitleaks, typos, lychee, osv-scanner, govulncheck, `docker compose config`, actionlint, zizmor, o TLC e o título do PR.

## Specs TLA+

O consumidor de eventos do `live` tem uma spec TLA+ em [`services/live/spec/`](./services/live/spec/README.md). O TLC a verifica no job `live / static` do CI, quando o `live` é **Serviço Afetado**, e na suíte noturna.

## Estado

Em fundação (marco M0). Rodam os serviços-exemplo, no profile `examples` do Compose, e o primeiro serviço de domínio, o `catalog`, no profile `catalog`; por enquanto ele serve só a lista de Competições.

## Dados

Os dados de partidas vêm do [StatsBomb Open Data](https://github.com/statsbomb/open-data), usado sob os termos de uso do StatsBomb, que exigem atribuição. Outras fontes serão listadas aqui à medida que entrarem.

## Licença

Licenciado sob a [PolyForm Noncommercial 1.0.0](./LICENSE.md). Uso pessoal, de estudo e de pesquisa é permitido; uso comercial exige uma licença à parte, a combinar com o autor.

Copyright (c) 2026 Gabriel Menezes.
