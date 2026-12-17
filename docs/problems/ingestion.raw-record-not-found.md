# `ingestion.raw-record-not-found`

**Status:** `404` · **Title:** Raw Record Not Found

## Quando ocorre

`GET /raw-records/{id}/versions` ou `GET /raw-records/{id}/versions/{version}/content` do serviço `ingestion` recebeu um `id` que é um UUID válido, mas nenhum Dado Bruto tem esse id, ou o Dado Bruto existe e não tem a versão pedida. O `detail` diz qual dos dois. O `instance` traz o caminho pedido, sem query string. Um `id` que não é UUID ou uma `version` menor que 1 é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id` ou `version`.

## O que o cliente deve fazer

Conferir o id e a versão. A lista em `GET /raw-records`, filtrada por `match` e `kind`, traz o id e a última versão de cada Dado Bruto, e `GET /raw-records/{id}/versions` traz as versões dele. Repetir a mesma requisição não muda o resultado enquanto nenhuma ingestão guardar o Dado Bruto ou a versão.
