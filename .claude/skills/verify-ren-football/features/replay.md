# Replay

O torcedor abre a página de uma Partida que pode ser reproduzida, clica em "Assistir ao Replay" e vê o Placar, o relógio e os momentos principais surgindo ao vivo. Ele pausa, acelera e encerra o Replay, volta a um momento já mostrado e retorna ao ponto ao vivo. O navegador fala direto com o `live`, por HTTP e WebSocket.

## Sub-features

- `replay-button` mostra "Assistir ao Replay" só na Partida que pode ser reproduzida; nas outras, ou com o `live` fora, a página fica igual, sem ele.
- `replay-scoreboard` mostra o Placar com os nomes dos Times, e a Disputa de Pênaltis à parte, só quando ela existe.
- `replay-clock` mostra minuto, segundo e período do evento mais adiantado.
- `replay-pitch` mostra no campo o evento atual, os até 5 anteriores e, quando o evento tem Quadro 360, os jogadores e a área visível, com a descrição em texto. O mandante ataca sempre para a direita e o visitante, para a esquerda.
- `replay-pitch-notice` mostra "A posição dos jogadores não está disponível nesta Partida." em `status "Aviso do campo"`, antes do primeiro evento, quando a Partida tem o arquivo do Quadro 360 e nenhum quadro casa com um evento. A Partida do stub tem quadros, então nela o aviso fica vazio.
- `replay-timeline` lista gols, chutes, cartões, substituições e períodos, do mais novo ao mais antigo.
- `replay-reconnect` mostra "Reconectando…" na queda, volta sozinho e não repete nada.
- `replay-announcements` anuncia cada momento novo uma vez em região viva; passe, condução e o que já tinha passado, não.
- `replay-commands` pausa e retoma pelo mesmo botão, muda a velocidade (1x, 2x, 5x, 10x e 30x) e encerra, só depois de confirmar. Com a confirmação aberta o Replay segue, e ela fecha sozinha se ele acabar. A tela mostra o estado e a velocidade que o `live` responde, não os pedidos. Comando que falha diz o motivo no próprio grupo.
- `replay-rewind` volta a qualquer evento já mostrado, pelo controle deslizante ou evento por evento. Placar, relógio, campo e linha do tempo são todos daquele ponto, e o Replay segue tocando. Os momentos que chegam nesse meio tempo só são anunciados na volta ao vivo.

## How to get to it (user POV)

- Página da Partida (`/matches/<id>`), botão "Assistir ao Replay".
- Link direto `/matches/<id>/replay#<id do Replay>`. O id fica só no fragmento, que não chega ao servidor do `web`.

## Driving it with Playwright (scripts/control.sh + journey.mjs)

Preconditions: modo A de pé e `doctor` com 0.

- **Jornada com evidência.** `node scripts/journey.mjs http://127.0.0.1:3100 <dir>`. Os passos `replay-goal`, `replay-freeze-frame-away`, `replay-rewound`, `replay-back-to-live`, `replay-end-asked` e `replay-completed` vêm depois de `match`. A jornada pausa o Replay antes de `replay-rewound` e o retoma depois de `replay-end-asked`, que abre a confirmação de "Encerrar" e cancela.
- **Botão.** Na Partida `15/08/2025 16:00`, `button "Assistir ao Replay"`. Na Partida `16/08/2025 08:30`, nenhum botão.
- **Tela.** Heading `Replay`; `status "Placar"` com `Arsenal FC 1 x 0 Chelsea FC`; `timer "Relógio"` com `12:41 1º tempo`; `list "Linha do tempo"` com `Gol de Lia Duarte (Arsenal FC)`, uns 5 s depois de abrir.
- **Campo.** `region "Campo"` com `img "Campo"`, descrita pelo texto do evento atual. No gol, `Gol de Lia Duarte (Arsenal FC), no ataque, pelo centro` e `Quadro 360: Arsenal FC com 3 jogadores e Chelsea FC com 2 jogadores na imagem`, com o anel perto do gol da direita. No cartão de Caio Telles, uns 2 s depois, os jogadores aparecem espelhados. Num evento sem posição, como `Fim do 1º tempo`, nenhum anel. Com movimento reduzido, o anel aparece sem animação.
- **Comandos.** `group "Controles do Replay"` com `button "Pausar"` (vira `Retomar`), `group "Velocidade"` e `button "Encerrar"`. "Encerrar" abre o `alertdialog "Encerrar o Replay?"`, com o foco em `button "Cancelar"`; só `button "Encerrar Replay"` encerra (com o mouse ou o toque, a partir de 1 s depois de abrir; pelo teclado, na hora), e Cancelar ou Esc fecham sem mudar nada. Ao fechar, o foco volta a "Encerrar". O botão indisponível fica no lugar, com `aria-disabled`, e não perde o foco.
- **Volta no tempo.** `group "Ponto da Partida"` com `slider "Ponto da Partida"`, `button "Evento anterior"`, `button "Próximo evento"`, `button "Voltar ao vivo"` (`Ir para o fim` quando o Replay acabou) e `status "Ponto exibido"`. No evento 4, antes do gol, Placar `Arsenal FC 0 x 0 Chelsea FC` e `No passado`; na volta, `Ao vivo` e o gol no Placar. No teclado, setas, Home e End movem o controle.
- **Fim.** Uns 17 s depois de abrir, a 1x e sem pausa: Placar `Arsenal FC 1 x 1 Chelsea FC`, estado `Concluído`, `Gol contra de Nina Prado (Arsenal FC)` na linha do tempo.
- **Reconexão.** `scripts/control.sh e2e replay` derruba a conexão e confere a volta. À mão, mate só o pid de `$RUN_DIR/live.pid`: `status "Conexão"` mostra `Reconectando…`, e o que já estava na tela fica.
- **Prova.** ARIA de `replay-goal`, `replay-freeze-frame-away`, `replay-rewound`, `replay-back-to-live`, `replay-end-asked` (só a confirmação e a região viva ficam na árvore) e `replay-completed`, screenshots e `live.log` com `watched after <index>`.

## Gotchas

- O stub toca um evento por segundo a 1x, só enquanto o Replay está em reprodução, e o Quadro 360 é só do evento atual: some no seguinte. Para olhar com calma, use os screenshots da jornada.
- O stub toca a Partida uma vez por processo, e quem encerra o Replay não o assiste de novo. Para ver do começo de novo, `down` + `up`; quem abre depois recebe o que já passou como histórico, sem anúncio.
- O stub, como o `live`, só responde à origem do `web`: abra em `http://127.0.0.1:3100`, e não em `localhost`. No modo B é o contrário, `http://localhost:3000`.
- O modo B exige o profile `live` e uma Partida ligada com eventos ingeridos.
