# `catalog.season-not-found`

**Status:** `404` · **Title:** Season Not Found

## Quando ocorre

`GET /seasons/{id}`, `GET /seasons/{id}/matches` ou `GET /seasons/{id}/teams` do serviço `catalog` recebeu um `id` que é um UUID válido, mas nenhuma Temporada do catálogo tem esse id; ou `GET /teams/{id}/squad` recebeu em `season` um UUID válido que não é o id de nenhuma Temporada. O `instance` traz o caminho pedido, sem query string. Um `id` ou um `season` que não é UUID é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id` ou `season`.

## O que o cliente deve fazer

Conferir o id, que é o do Ren Football e nunca o de uma Fonte de Dados. A lista em `GET /competitions/{id}/seasons` traz o id de cada Temporada da Competição. Repetir a mesma requisição não muda o resultado enquanto a Temporada não entrar no catálogo.
