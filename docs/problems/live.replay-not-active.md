# `live.replay-not-active`

**Status:** `409` · **Title:** Replay Not Active

## Quando ocorre

`POST /replays/{id}/pause`, `/resume`, `/speed` ou `/end`, no serviço `live`, recebeu um Replay que já está `COMPLETED` ou `ENDED`. Ele não aceita mais comandos, e o `detail` diz o estado. O comando pode chegar depois do último evento, ou depois de o Replay ser encerrado, abandonado por dez minutos sem ninguém assistindo ou interrompido porque não dava para continuar.

## O que o cliente deve fazer

Parar de oferecer os comandos e mostrar o Replay como terminado. Os eventos e o Placar continuam legíveis até ele expirar. Para assistir de novo, criar outro Replay da mesma Partida. Depois de um `503` em `/end`, este código quer dizer que o Replay já terminou.
