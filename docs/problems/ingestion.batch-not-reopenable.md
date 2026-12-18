# `ingestion.batch-not-reopenable`

**Status:** `409` · **Title:** Ingestion Batch Not Reopenable

## Quando ocorre

A porta de gestão do serviço `ingestion` recebeu um pedido de reabertura que o estado do Lote de Ingestão não admite. Só um lote `FAILED` ou `REJECTED` reabre.

- `POST /batches/{id}/reopening`: o lote está `PENDING`, esperando um worker ou nas mãos de um, ou `INGESTED`. O `detail` nomeia o lote e o estado dele; o `instance` é o caminho pedido. O lote fica como estava.
- `POST /reopenings`: o `state` pedido é `PENDING` ou `INGESTED`. O `detail` nomeia o estado; o `instance` é `/reopenings`. Nenhum lote muda.

Um id que nenhum lote tem é outro erro: [`ingestion.batch-not-found`](ingestion.batch-not-found.md).

## O que o cliente deve fazer

Consultar o lote em `GET /batches/{id}` da API de leitura antes de reabrir. Um lote `PENDING` já está na fila e será ingerido pelos workers; um lote `INGESTED` não tem o que reprocessar. Para reprocessar uma Partida num commit novo do Open Data, planeje a edição de novo depois de trocar o commit na configuração. Repetir o mesmo pedido não muda o resultado enquanto o lote não ficar `FAILED` ou `REJECTED`.
