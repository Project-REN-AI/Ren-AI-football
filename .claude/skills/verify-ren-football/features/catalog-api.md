# API do catálogo

O serviço `catalog` expõe REST de leitura (Competições, Temporadas, Partidas, Times) conforme `contracts/catalog/openapi.yaml`, alimentado pela Sincronização com o football-data.org.

## Sub-features

- `api-competitions` `GET /competitions?offset=&limit=` paginado.
- `api-detail` `GET /competitions/{id}`, `/competitions/{id}/seasons`, `/seasons/{id}`, `/seasons/{id}/matches`, `/seasons/{id}/teams`, `/matches/{id}`, `/teams/{id}`.
- `api-sync` Sincronização: sem `FOOTBALL_DATA_API_KEY` cada Competição fica `FAILED` / `missing-credentials`.
- `api-readyz` `/readyz` só pronto com Postgres alcançável.

## How to get to it (user POV)

- `curl` em `http://localhost:8084` com o profile `catalog` de pé (modo B).

## Driving it with curl (modo B)

Preconditions: `docker compose --profile catalog ps` com tudo `healthy`.

- **Listar.** `curl -s "http://localhost:8084/competitions?offset=0&limit=50"`. JSON com `items`, `offset`, `limit`, `total`.
- **Detalhe.** Pegue um `id` e chame `/competitions/<id>/seasons`. 200 com a lista.
- **Inexistente.** `curl -i http://localhost:8084/matches/00000000-0000-4000-8000-000000000000`. 404 Problem JSON.
- **Prova.** Corpo e status de cada chamada, mais `docker compose logs catalog`.

## Gotchas

- Sem a chave da API, a lista pode vir vazia: isso é o comportamento esperado, não falha de subida.
- Postgres em tmpfs: os dados somem a cada `down`.
- Sem Docker, esta feature não é verificável; o stub do modo A só reproduz o contrato, não o serviço.
