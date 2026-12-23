# `live.match-not-replayable`

**Status:** `422` · **Title:** Match Not Replayable

## Quando ocorre

`POST /replays`, no serviço `live`, recebeu uma Partida que não dá para reproduzir. Nenhum Replay é criado, e o `detail` diz o motivo:

- o catálogo não tem a Partida, ou ela não tem Ligação de Partida vigente `LINKED` ou `CREATED`;
- o `ingestion` não tem os eventos dela, ou os eventos ou o Quadro 360 ingeridos estão fora do schema do Open Data;
- um evento tem tipo ou valor desconhecido, não tem um campo obrigatório, ou falta na sequência. O `detail` traz o número do evento.

## O que o cliente deve fazer

Consultar `GET /matches/{id}/replayability` antes de oferecer o Replay. A consulta não lê os eventos, então não vê o último motivo da lista. Repetir o pedido só adianta depois que a Partida for ligada ou reingerida.
