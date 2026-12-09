# `catalog.player-not-found`

**Status:** `404` · **Title:** Player Not Found

## Quando ocorre

`GET /players/{id}` do serviço `catalog` recebeu um `id` que é um UUID válido, mas nenhum Jogador do catálogo tem esse id. O `instance` traz o caminho pedido, sem query string. Um `id` que não é UUID é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id`.

## O que o cliente deve fazer

Conferir o id, que é o do Ren Football e nunca o de uma Fonte de Dados. O Elenco de um Time numa Temporada, em `GET /teams/{id}/squad?season=<id>`, traz o id de cada Jogador. Repetir a mesma requisição não muda o resultado enquanto o Jogador não entrar no catálogo.
