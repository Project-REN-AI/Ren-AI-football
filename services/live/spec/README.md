# Spec TLA+ do consumidor idempotente

Modela o consumidor de `MatchEvent`, escrito antes dele (D19 da spec #349): entrega repetida, queda em qualquer passo, retry fora de ordem, DLQ e reprocessamento. O TLC percorre todos os estados de cada modelo que tem de passar; numa variante, para no primeiro erro.

## Como rodar

Precisa de Java e do `tla2tools.jar` na versão e no hash que o `ci.yml` fixa. Da raiz do repositório:

```sh
bun scripts/model-check/main.ts --tlc <tla2tools.jar> services/live/spec
```

O [`models.json`](./models.json) lista cada modelo e como ele tem de terminar. O script sai com 1 se algum terminar de outro jeito, inclusive uma variante reprovada pelo motivo errado, e com 2 se o TLC não rodou.

| Modelo | O que cobre | Tem de terminar em |
|---|---|---|
| `TwoReplays` | dois Replays na mesma partição, com um distúrbio | sem erro |
| `TwoEventsOfOneReplay` | dois eventos bem formados do mesmo Replay, com um distúrbio | sem erro |
| `MalformedEvent` | um evento bem formado e um malformado, com dois distúrbios | sem erro |
| `Progress` | progresso de um evento, com dois distúrbios | sem erro |
| `ProgressOfTwoEvents` | progresso de dois eventos bem formados do mesmo Replay, em qualquer ordem, sem distúrbio | sem erro |
| `ReprocessingOfTwoEvents` | progresso e reprocessamento de dois eventos bem formados do mesmo Replay, com um distúrbio e um só tópico de retry | sem erro |
| `ProgressOfTwoReplays` | progresso e reprocessamento com dois Replays, com um distúrbio e um só tópico de retry | sem erro |
| `ProgressPastMalformedEvent` | progresso ao lado de um evento malformado, com um distúrbio | sem erro |
| `CommitBeforeStore` | variante que confirma o offset antes de gravar | `NoOffsetCommittedUnsettled` violada |
| `CounterScoreboard` | variante que conta por contador | `NoEventCountsTwice` violada |
| `RetryInPlace` | variante que refaz no mesmo tópico, sem limite | propriedade de progresso violada |

Um distúrbio é uma queda do processo, uma publicação repetida ou um reprocessamento da DLQ. O limite deles mantém finito o número de estados. A falha da Cassandra não gasta distúrbio: toda gravação pode falhar.

## O que se garante

Cada garantia foi verificada nos limites da tabela acima, não para qualquer número de Replays, eventos, distúrbios ou tópicos de retry.

- `NoEventCountsTwice`: nenhum evento conta duas vezes no Placar.
- `NoOffsetCommittedUnsettled`: toda mensagem com offset confirmado tem o evento gravado, espera num tópico de retry, está na DLQ ou é de Replay expirado. Vale para cada publicação: a mensagem reprocessada não se apoia na cópia antiga da DLQ.
- `MalformedGoesStraightToDeadLetters`: o evento malformado nunca é gravado nem passa por retry.
- `NoRowOutlivesItsReplay`: evento de Replay expirado não é gravado.
- `ReprocessingRepublishesOnlyWhatIsMissing`: o reprocessamento devolve ao tópico principal todo evento que ainda não foi gravado, e só ele; o de Replay expirado é descartado. Só uma queda ou uma interrupção deixa eventos por devolver, e o próximo comando os pega.
- `WellFormedEventIsDeadLetteredOnlyAfterTheLastRetry`: evento bem formado só chega à DLQ depois de falhar no último retry.
- `NoOffsetCommittedWithoutNotifying`: toda mensagem com offset confirmado avisou o WebSocket, espera num tópico de retry, está na DLQ ou é de Replay expirado.
- `FailedMessageMovesToTheNextRetryTopic`: a mensagem que falhou entra no tópico de retry seguinte, sem pular nenhum, e do último vai à DLQ.
- `EveryStepFollowsTheTable`: toda mudança em `step` é uma linha da tabela da próxima seção, com o efeito que ela nomeia, ou uma queda; e só a mensagem em `settled` tem o offset confirmado, uma por vez.
- `CrashRestartsEveryLoop`: a queda devolve todos os laços a `received`, interrompe o reprocessamento e não muda tópico, DLQ nem linha gravada.
- `OnlyStoredEventsAreNotified`: só a mensagem que acabou de ser gravada é avisada ao WebSocket.
- `ReprocessingTakesExactlyTheDeadLettersInScope`: o comando pega exatamente os eventos que estão na DLQ naquele instante, os do Replay pedido ou os de todos.
- `ReprocessingRepublishesEachEventOnce`: um comando não devolve o mesmo evento duas vezes.
- `EveryLiveEventIsStoredOrDeadLettered`: com as dependências de volta, todo evento bem formado de Replay vivo é gravado ou chega à DLQ.
- `EveryTopicDrains`: com as dependências de volta, nenhum tópico fica parado.
- `EveryReprocessingEnds`: com as dependências de volta, todo reprocessamento termina, completo ou interrompido.

"Dependências de volta" é a condição `EnabledStepsEventuallyHappen`: um passo que pode acontecer acaba acontecendo. Kafka ou Cassandra fora do ar são o passo que demora.

## Do modelo ao código

Cada tópico (`0` é o principal; `1`, `2` e `3` são os de retry) tem o próprio laço, e uma mensagem passa por estes estados em `step`:

| De | Ação | Para |
|---|---|---|
| `received` | `Store`: grava a linha | `stored` |
| `received` | `StoreFails` ou `StoreTimesOutAfterWriting`: a gravação falhou, ou expirou depois de gravar | `failed` |
| `received` | `DiscardExpired`: o Replay expirou | `settled` |
| `received` | `SendToDeadLetters`: fora do schema | `settled` |
| `stored` | `NotifyWebSocket` | `settled` |
| `failed` | `SendToNextRetry`: o Kafka aceitou no próximo tópico | `settled` |
| `failed` | `SendToDeadLetters`: esgotou o último retry e o Kafka aceitou | `settled` |
| `settled` | `CommitOffset` | próxima mensagem |

No código, o `internal/consumer` tem um laço para cada `DeliveryStage`, e o `internal/adapter/kafka` dá a cada um o próprio tópico e grupo:

| No modelo | No código |
|---|---|
| tópicos `0`, `1`, `2` e `3` | `FirstDelivery`, `FirstRetry`, `SecondRetry` e `LastRetry` |
| `Store` | `store` devolve `Stored` ou `Repeated` |
| `DiscardExpired` | `store` devolve `Expired` |
| `StoreFails`, `StoreTimesOutAfterWriting` | `store` devolve erro; no segundo caso, a tentativa que grava de novo devolve `Repeated` |
| `NotifyWebSocket` | `settle` chama `Observer.Notified`, que o `app` liga ao `internal/websocket` |
| `SendToNextRetry` | `sendToNextRetry`, que espera o Kafka aceitar |
| `SendToDeadLetters` | `sendToDeadLetters`, que espera o Kafka aceitar |
| `CommitOffset` | `settle` devolve `nil`, e o adapter confirma o offset em lote |
| `StartReprocessing` | `DeadLetters.Reprocess` ou `ReprocessReplay`, do `internal/domain`; o `Read` da DLQ fixa o fim de cada partição |
| `ReprocessEvent` | `consider`: conta o expirado e o já gravado e chama `Republish` para o que falta |
| `AbortReprocessing` | uma dependência falha ou quem pediu vai embora: o comando para e devolve o que fez até ali |
| `reprocessing = {}` em `StartReprocessing` | o segundo comando é recusado com `live.reprocessing-in-progress` |

`NotifyWebSocket` só põe o evento, já gravado, na fila em memória de cada conexão, e não falha nem espera pelo navegador. A conexão com a fila cheia é fechada, e o navegador lê da Cassandra o que faltou ao se reconectar. O evento repetido também é avisado, porque uma queda pode ter interrompido o aviso da primeira vez.

`Crash` devolve todos os laços a `received` na primeira mensagem não confirmada e interrompe o reprocessamento. `AbortReprocessing` só interrompe o reprocessamento, e não gasta distúrbio: pode acontecer a qualquer momento.

## O que fica fora do modelo

- **Os atrasos de 1 s, 10 s e 60 s.** Qualquer demora é possível, o que inclui o retry que chega depois de eventos mais novos.
- **O TTL das linhas.** O modelo grava e confere a expiração num passo só. No código, o tempo restante vai no `USING TTL`, e na Cassandra `TTL 0` quer dizer "nunca expira": tempo restante zero ou negativo é descarte, não gravação.
- **A retenção de 7 dias da DLQ**, maior que as 24 h de vida do Replay.
- **A mensagem sem Replay e `index` legíveis**, que o reprocessamento só conta.
- **A distância entre conferir e devolver.** O modelo confere e devolve o evento num passo só; o código faz em dois. A cópia que outro caminho grava entre um e outro volta assim mesmo ao tópico principal, regrava a mesma linha e conta como `repeated`.
- **A entrega ao navegador.** O modelo termina no aviso, que no código não falha. Se a conexão cai antes da entrega, o evento está na Cassandra, e a reconexão o relê.
- **Commit em lote.** O modelo confirma mensagem a mensagem; em lote, o offset só pode avançar até antes da primeira mensagem que ainda não está `settled`.

## O que o modelo mostrou

Um evento pode estar gravado e nunca ter sido avisado ao WebSocket. Basta uma gravação que a Cassandra aplica mas responde com timeout, se nenhuma tentativa seguinte der certo: a mensagem vai à DLQ, e o reprocessamento a ignora porque a linha já existe. O Placar fica certo, porque sai das linhas; a tela aberta só vê o evento ao reler da Cassandra.
