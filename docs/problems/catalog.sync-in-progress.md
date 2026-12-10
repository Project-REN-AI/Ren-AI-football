# `catalog.sync-in-progress`

**Status:** `409` · **Title:** Catalog Sync In Progress

## Quando ocorre

`POST /sync`, na porta de gestão do serviço `catalog`, pediu uma Sincronização do Catálogo enquanto outra Sincronização ou um expurgo está rodando, em qualquer réplica: quem roda segura o lock global do catálogo (ADR-0023). A nova Sincronização não começa e nada é registrado. A agendada, nesse mesmo caso, pula a vez sem registrar nada e sem responder a ninguém.

`POST /data-providers/<fonte>/purge`, na mesma porta, pediu o expurgo de uma Fonte de Dados enquanto uma Sincronização ou outro expurgo segura o mesmo lock. Nada é expurgado.

## O que o cliente deve fazer

Não disparar de novo: a Sincronização que está rodando já traz o catálogo. Acompanhar o desfecho dela com `GET /sync/latest`. Se precisar de outra depois, disparar quando ela tiver `finishedAt`. Um lock de réplica que caiu expira sozinho em até 60 s.

Para o expurgo, repetir depois que a Sincronização terminar (`finishedAt` em `GET /sync/latest`): o expurgo é síncrono e responde `200` só quando o que ele apagou já foi gravado.
