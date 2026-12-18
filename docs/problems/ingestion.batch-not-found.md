# `ingestion.batch-not-found`

**Status:** `404` · **Title:** Ingestion Batch Not Found

## Quando ocorre

`GET /batches/{id}` do serviço `ingestion`, ou `POST /batches/{id}/reopening` da porta de gestão dele, recebeu um `id` que é um UUID válido, mas nenhum Lote de Ingestão tem esse id. O `instance` traz o caminho pedido, sem query string. Um `id` que não é UUID é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id`.

## O que o cliente deve fazer

Conferir o id. A lista em `GET /batches`, filtrada por `competition`, `season` e `state`, traz o id de cada Lote de Ingestão. Repetir a mesma requisição não muda o resultado enquanto nenhum planejamento criar o lote; a reabertura não cria lote.
