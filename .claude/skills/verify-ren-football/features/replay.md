# Replay

O torcedor abre a página de uma Partida que pode ser reproduzida, clica em "Assistir ao Replay" e vê o Placar, o relógio e os momentos principais surgindo ao vivo. O navegador fala direto com o `live`, por HTTP e WebSocket.

## Sub-features

- `replay-button` mostra "Assistir ao Replay" só na Partida que pode ser reproduzida; nas outras, ou com o `live` fora, a página fica igual, sem ele.
- `replay-scoreboard` mostra o Placar com os nomes dos Times, e a Disputa de Pênaltis à parte, só quando ela existe.
- `replay-clock` mostra minuto, segundo e período do evento mais adiantado.
- `replay-pitch` mostra no campo o evento atual, os até 5 anteriores e, quando o evento tem Quadro 360, os jogadores e a área visível, com a descrição em texto. O mandante ataca sempre para a direita e o visitante, para a esquerda.
- `replay-timeline` lista gols, chutes, cartões, substituições e períodos, do mais novo ao mais antigo.
- `replay-reconnect` mostra "Reconectando…" na queda, volta sozinho e não repete nada.
- `replay-announcements` anuncia cada momento novo uma vez em região viva; passe, condução e o que já tinha passado, não.

## How to get to it (user POV)

- Página da Partida (`/matches/<id>`), botão "Assistir ao Replay".
- Link direto `/matches/<id>/replay#<id do Replay>`. O id fica só no fragmento, que não chega ao servidor do `web`.

## Driving it with Playwright (scripts/control.sh + journey.mjs)

Preconditions: modo A de pé e `doctor` com 0.

- **Jornada com evidência.** `node scripts/journey.mjs http://127.0.0.1:3100 <dir>`. Os passos `replay-goal`, `replay-freeze-frame-away` e `replay-completed` vêm depois de `match`.
- **Botão.** Na Partida `15/08/2025 16:00`, `button "Assistir ao Replay"`. Na Partida `16/08/2025 08:30`, nenhum botão.
- **Tela.** Heading `Replay`; `status "Placar"` com `Arsenal FC 1 x 0 Chelsea FC`; `timer "Relógio"` com `12:41 1º tempo`; `list "Linha do tempo"` com `Gol de Lia Duarte (Arsenal FC)`, uns 5 s depois de abrir.
- **Campo.** `region "Campo"` com `img "Campo"`, descrita pelo texto do evento atual. No gol, `Gol de Lia Duarte (Arsenal FC), no ataque, pelo centro` e `Quadro 360: Arsenal FC com 3 jogadores e Chelsea FC com 2 jogadores na imagem`, com o anel perto do gol da direita. No cartão de Caio Telles, uns 2 s depois, os jogadores aparecem espelhados. Num evento sem posição, como `Fim do 1º tempo`, nenhum anel. Com movimento reduzido, o anel aparece sem animação.
- **Fim.** Uns 17 s depois de abrir: Placar `Arsenal FC 1 x 1 Chelsea FC`, estado `Concluído`, `Gol contra de Nina Prado (Arsenal FC)` na linha do tempo.
- **Reconexão.** `scripts/control.sh e2e replay` derruba a conexão e confere a volta. À mão, mate só o pid de `$RUN_DIR/live.pid`: `status "Conexão"` mostra `Reconectando…`, e o que já estava na tela fica.
- **Prova.** ARIA de `replay-goal`, `replay-freeze-frame-away` e `replay-completed`, screenshots e `live.log` com `watched after <index>`.

## Gotchas

- O stub toca um evento por segundo, e o Quadro 360 é só do evento atual: some no seguinte. Para olhar com calma, use os screenshots da jornada.
- O stub toca a Partida uma vez por processo. Para ver do começo de novo, `down` + `up`; quem abre depois recebe o que já passou como histórico, sem anúncio.
- O stub, como o `live`, só responde à origem do `web`: abra em `http://127.0.0.1:3100`, e não em `localhost`. No modo B é o contrário, `http://localhost:3000`.
- O modo B exige o profile `live` e uma Partida ligada com eventos ingeridos.
