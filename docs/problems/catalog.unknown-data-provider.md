# `catalog.unknown-data-provider`

**Status:** `422` · **Title:** Unknown Data Provider

## Quando ocorre

`POST /data-providers/<fonte>/purge`, na porta de gestão do serviço `catalog`, pediu o expurgo de uma Fonte de Dados que o serviço não conhece. Hoje ele conhece só `football-data` (football-data.org). Nada é expurgado, o lock do catálogo não é tomado e nenhum `CatalogChanged` é emitido.

## O que o cliente deve fazer

Conferir o nome da Fonte: é o que o serviço usa na Referência Externa, como `football-data`, e não o nome comercial nem o domínio dela. Repetir a mesma requisição não muda o resultado; uma resposta `200` com todas as contagens em zero, essa sim, quer dizer que a Fonte é conhecida e não tinha nada no catálogo.
