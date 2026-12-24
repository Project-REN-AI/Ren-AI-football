# Mapa de verificação do Ren Football

Fonte mantida para verificar o comportamento visível do Ren Football. Leia o índice antes de dirigir o app e use o arquivo da feature como receita.

## Pré-condições de base

- Modo A (sem Docker): `scripts/control.sh up` com `RUN_DIR` próprio; web em `http://127.0.0.1:3100`, stub do catálogo em `http://127.0.0.1:8090` com os dados de `web/e2e/catalog-stub/mappings/catalog.json`; stub do `live` em `http://127.0.0.1:8095` com a Partida de `web/e2e/live-stub/synthetic-match.ts`.
- Modo B (Docker): `docker compose --profile catalog up -d --build`; web em `:3000`, catálogo em `:8084`. Os dados vêm da Sincronização com o football-data.org e exigem `FOOTBALL_DATA_API_KEY`.
- `scripts/control.sh doctor` sai com 0 antes de dirigir.
- Nunca dirija uma instância que esta execução não subiu.

## Dados do stub (modo A)

- Competições: `Premier League` (England) e `Campeonato Brasileiro Série A` (Brazil).
- Premier League: temporadas `2025/26` (atualizada em 09/12/2026 00:12) e `2024/25`.
- 2025/26: partidas Arsenal FC x Chelsea FC em 15/08/2025 16:00 (Encerrada, 4 x 2), 16/08/2025 08:30 (Adiada), 24/05/2026 12:00 (Agendada); times `Arsenal` e `Chelsea FC`.
- Replay: só a Partida de 15/08/2025 16:00 pode ser reproduzida; tem 17 eventos inventados e termina 1 x 1, sem relação com o Resultado do catálogo.
- Time Arsenal: nomes anteriores `Arsenal FC` e `Woolwich Arsenal`.

## Convenções

- Papéis ARIA e nomes acessíveis (em português), nunca posição no DOM.
- Prova de UI: snapshot ARIA + screenshot por passo, com a URL; mais o `stub.log` mostrando as chamadas ao catálogo.
- Não relate um caminho pulado como verificado por outro.

## Features

- [Navegação do catálogo](./catalog-navigation.md): Competições → Competição → Temporada → Partida → Time, com trilha e rodapé de atribuição.
- [Replay](./replay.md): botão na página da Partida e tela com Placar, relógio, linha do tempo e reconexão.
- [Estados de erro](./error-states.md): página com catálogo indisponível ou recurso inexistente, e o 404 Problem da rota `/api`.
- [Shell e início](./shell-home.md): página inicial com placar, navegação principal, busca, botões do cabeçalho.
- [API do catálogo](./catalog-api.md): REST do serviço `catalog` (só modo B).
- [Serviços-exemplo e observabilidade](./examples-observability.md): `/greetings` dos três exemplos e telemetria no Grafana (só modo B).
