# `ingestion.unknown-edition`

**Status:** `422` · **Title:** Unknown Edition

## Quando ocorre

`POST /plans` da porta de gestão do serviço `ingestion` recebeu `competition` e `season` de uma edição do StatsBomb Open Data que não está na lista de edições da configuração do serviço. Nenhum Lote de Ingestão é criado e o Open Data não é lido. O `detail` nomeia a competição e a temporada pedidas; o `instance` é `/plans`. Mandar só um dos dois parâmetros é outro erro: [`common.invalid-request`](common.invalid-request.md), com `parameter` igual ao que falta.

## O que o cliente deve fazer

Conferir os ids do StatsBomb da edição contra a lista `editions` da configuração do `ingestion`, ou acrescentar a edição a ela e reiniciar o serviço. Sem `competition` e `season`, o planejamento cobre todas as edições da configuração. Repetir a mesma requisição não muda o resultado enquanto a configuração não mudar.
