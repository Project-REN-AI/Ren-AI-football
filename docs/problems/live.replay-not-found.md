# `live.replay-not-found`

**Status:** `404` · **Title:** Replay Not Found

## Quando ocorre

`GET /replays/{id}`, ou uma das rotas abaixo dela, inclusive a de um comando, no serviço `live`, recebeu um id que nenhum Replay tem. O Replay nunca existiu ou expirou: ele deixa de existir 24 h depois de criado.

## O que o cliente deve fazer

Conferir o id, que é o da resposta de `POST /replays`. Se o Replay expirou, criar outro da mesma Partida.
