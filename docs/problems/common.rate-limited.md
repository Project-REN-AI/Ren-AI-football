# `common.rate-limited`

**Status:** `429` · **Title:** Rate Limited

## Quando ocorre

O cliente passou do limite de requisições do serviço. A resposta traz o cabeçalho `Retry-After`.

## O que o cliente deve fazer

Esperar o tempo indicado em `Retry-After` antes de tentar de novo e reduzir o ritmo das requisições.
