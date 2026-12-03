# `common.not-found`

**Status:** `404` · **Title:** Not Found

## Quando ocorre

O recurso pedido não existe, ou a rota não existe no serviço. O `instance` traz o caminho pedido, sem query string.

## O que o cliente deve fazer

Conferir o caminho e o identificador do recurso. Repetir a mesma requisição não muda o resultado enquanto o recurso não for criado.
