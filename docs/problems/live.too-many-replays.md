# `live.too-many-replays`

**Status:** `429` · **Title:** Too Many Replays

## Quando ocorre

`POST /replays`, no serviço `live`, chegou com o teto de Replays ativos já ocupado. Contam os Replays `PLAYING` e `PAUSED`, e os que estão sendo criados. O teto é 10, ou o valor de `REPLAY_MAX_ACTIVE`, e o `detail` diz qual. Nenhum Replay é criado.

## O que o cliente deve fazer

Encerrar um Replay que não usa mais, com `POST /replays/{id}/end`, e pedir de novo. Sem isso, a vaga abre quando um Replay publica o último evento, expira, não chega a ser criado ou fica dez minutos sem ninguém assistindo. A resposta não traz `Retry-After`, porque o serviço não sabe quando isso acontece.
