# `catalog.team-not-found`

**Status:** `404` · **Title:** Team Not Found

## Quando ocorre

`GET /teams/{id}` ou `GET /teams/{id}/squad` do serviço `catalog` recebeu um `id` que é um UUID válido, mas nenhum Time do catálogo tem esse id. O `instance` traz o caminho pedido, sem query string. Um `id` que não é UUID é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id`.

## O que o cliente deve fazer

Conferir o id, que é o do Ren Football e nunca o de uma Fonte de Dados. A lista em `GET /seasons/{id}/teams` traz o id de cada Time da Temporada, e cada Partida traz o id dos seus dois Times. Repetir a mesma requisição não muda o resultado enquanto o Time não entrar no catálogo.
