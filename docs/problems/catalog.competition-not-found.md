# `catalog.competition-not-found`

**Status:** `404` · **Title:** Competition Not Found

## Quando ocorre

`GET /competitions/{id}` ou `GET /competitions/{id}/seasons` do serviço `catalog` recebeu um `id` que é um UUID válido, mas nenhuma Competição do catálogo tem esse id. O `instance` traz o caminho pedido, sem query string. Um `id` que não é UUID é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual a `id`.

## O que o cliente deve fazer

Conferir o id, que é o do Ren Football e nunca o de uma Fonte de Dados. A lista em `GET /competitions` traz o id de cada Competição. Repetir a mesma requisição não muda o resultado enquanto a Competição não entrar no catálogo.
