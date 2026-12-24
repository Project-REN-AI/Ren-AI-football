# `live.reprocessing-in-progress`

**Status:** `409` · **Title:** Reprocessing In Progress

## Quando ocorre

`POST /dead-letters/reprocessing`, na porta de gestão do serviço `live`, pediu o reprocessamento da DLQ enquanto outro ainda roda no mesmo processo, seja de um Replay, seja de todos. O novo não começa e nada é republicado.

## O que o cliente deve fazer

Esperar o que está rodando terminar e repetir o comando se ainda precisar dele. O fim de cada reprocessamento sai no log do `live`, com o que foi feito. Repetir é inofensivo: o evento já gravado não volta ao tópico principal.
