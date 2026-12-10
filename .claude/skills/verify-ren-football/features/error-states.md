# Estados de erro

Quando o catálogo falha ou o recurso não existe, a página mantém o shell e a trilha e mostra um `alert`; rotas sob `/api` que não existem respondem um Problem JSON.

## Sub-features

- `err-upstream` catálogo indisponível ou com resposta inesperada: alert "Um serviço de que dependemos está fora do ar. Tente novamente em instantes."
- `err-not-found` recurso inexistente com Problem 404 do catálogo (só verificável no modo B ou com stub que responda Problem).
- `err-api-404` `GET /api/<qualquer>` responde 404 `application/problem+json`, `code` `common.not-found`, com `traceId`.

## How to get to it (user POV)

- Link direto para um id que não existe, ex. `/matches/00000000-0000-4000-8000-000000000000`.
- Catálogo fora do ar (pare o stub ou o container `catalog`) e abra `/competitions`.
- `curl -i http://127.0.0.1:3100/api/nope`.

## Driving it with Playwright (scripts/control.sh + journey.mjs)

Preconditions: modo A de pé.

- **Id inexistente.** `journey.mjs` termina em `07-match-not-found`. Heading `Partida`, trilha `Competições › Partida`, `alert` com a mensagem de serviço fora do ar (o stub responde 404 em texto puro).
- **Catálogo fora.** Mate só o pid de `$RUN_DIR/stub.pid` e abra `/competitions`. Espere o `alert`. Suba de novo com `down` + `up`.
- **API 404.** `curl -i http://127.0.0.1:3100/api/nope`. Status 404, `content-type: application/problem+json`, corpo com `"code":"common.not-found"`.

## Gotchas

- O stub devolve 404 sem corpo Problem, então o web trata como falha do serviço, não como "não encontrado". A mensagem de recurso inexistente só se prova no modo B (ou estendendo o stub com um Problem válido do `contracts/catalog/openapi.yaml`, fora do repo).
- A resposta HTTP da página com erro vem 200; julgue pelo `alert`, não pelo status.
