# `common.method-not-allowed`

**Status:** `405` · **Title:** Method Not Allowed

## Quando ocorre

A rota existe, mas não aceita o método HTTP usado. A resposta traz o cabeçalho `Allow` com os métodos aceitos.

## O que o cliente deve fazer

Repetir a requisição com um dos métodos do cabeçalho `Allow`.
