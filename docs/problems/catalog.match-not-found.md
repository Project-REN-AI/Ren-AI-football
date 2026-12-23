# `catalog.match-not-found`

**Status:** `404` · **Title:** Match Not Found

## Quando ocorre

`GET /matches/{id}` do serviço `catalog`, ou `GET /matches/{id}/references/{provider}` na porta de gestão dele, recebeu um `id` que é um UUID válido, mas nenhuma Partida do catálogo tem esse id. O `instance` traz o caminho pedido, sem query string. Um `id` que não é UUID é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id`.

## O que o cliente deve fazer

Conferir o id, que é o do Ren Football e nunca o de uma Fonte de Dados. A lista em `GET /seasons/{id}/matches` traz o id de cada Partida da Temporada. Repetir a mesma requisição não muda o resultado enquanto a Partida não entrar no catálogo.
