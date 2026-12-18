# `catalog.match-link-not-found`

**Status:** `404` · **Title:** Match Link Not Found

## Quando ocorre

`GET /match-links/{provider}/{match}` ou `POST /match-links/{provider}/{match}/relinking`, na porta de gestão do serviço `catalog`, recebeu uma Partida pela Fonte de Dados e pelo id que ela dá à Partida, mas nenhuma Ligação de Partida foi registrada para ela: nenhum Lote de Ingestão dessa Partida foi consumido pelo `catalog`. O `instance` traz o caminho pedido, sem query string.

## O que o cliente deve fazer

Conferir a Fonte de Dados (por exemplo, `statsbomb`) e o id da Partida nela, que são os de `match` em `GET /match-links`. Uma Partida que nunca foi ingerida só ganha Ligação quando o Lote de Ingestão dela é consumido; religar não cria a primeira.
