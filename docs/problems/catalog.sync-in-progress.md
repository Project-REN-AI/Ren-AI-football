# `catalog.sync-in-progress`

**Status:** `409` · **Title:** Catalog Sync In Progress

## Quando ocorre

`POST /sync`, na porta de gestão do serviço `catalog`, pediu uma Sincronização do Catálogo enquanto outra está rodando, em qualquer réplica: ela segura o lock global do catálogo (ADR-0023). A nova Sincronização não começa e nada é registrado. A agendada, nesse mesmo caso, pula a vez sem registrar nada e sem responder a ninguém.

## O que o cliente deve fazer

Não disparar de novo: a Sincronização que está rodando já traz o catálogo. Acompanhar o desfecho dela com `GET /sync/latest`. Se precisar de outra depois, disparar quando ela tiver `finishedAt`. Um lock de réplica que caiu expira sozinho em até 60 s.
