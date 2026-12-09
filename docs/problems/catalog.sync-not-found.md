# `catalog.sync-not-found`

**Status:** `404` · **Title:** Catalog Sync Not Found

## Quando ocorre

`GET /sync/{id}`, na porta de gestão do serviço `catalog`, recebeu um `id` que é um UUID válido, mas nenhuma Sincronização do Catálogo tem esse id; ou `GET /sync/latest` foi pedido antes de qualquer Sincronização começar. O `instance` traz o caminho pedido, sem query string. Um `id` que não é UUID é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id`.

## O que o cliente deve fazer

Conferir o id, que é o devolvido por `POST /sync` (no corpo e no `Location`). Sem nenhuma Sincronização registrada, disparar uma com `POST /sync` ou esperar a agendada diária.
