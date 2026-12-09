# `catalog.unknown-competition`

**Status:** `422` · **Title:** Unknown Competition

## Quando ocorre

`POST /sync?competition=<código>`, na porta de gestão do serviço `catalog`, pediu a Sincronização do Catálogo de uma Competição que não está na configuração do serviço (`catalog-sync.competitions`). Nenhuma Sincronização é registrada.

## O que o cliente deve fazer

Usar o código de uma Competição configurada, como `PL`, ou omitir `competition` para sincronizar todas. Para sincronizar uma Competição nova, acrescentá-la à configuração do serviço; repetir a mesma requisição antes disso não muda o resultado.
