# Observabilidade local: `otel-lgtm`

As convenções do [`compose.yaml`](../compose.yaml) (profiles, `mem_limit` e orçamento da C02) estão no [README](../README.md#ambiente-local).

O serviço `otel-lgtm` (imagem `grafana/otel-lgtm`: Collector, Tempo, Loki, Prometheus e Grafana num container só) não tem profile, então sobe junto com qualquer profile (ADR-0009). Ele ocupa 1,5 GB do orçamento de cada profile.

| Porta no host | Porta no container | Para quê      |
| ------------- | ------------------ | ------------- |
| `3001`        | `3000`             | UI do Grafana |
| `4317`        | `4317`             | OTLP gRPC     |
| `4318`        | `4318`             | OTLP HTTP     |

As portas escutam só em `127.0.0.1`. A UI fica na `3001` do host porque a `3000` é a do `web` (Next.js).

## Abrir o Grafana

1. Suba o serviço: `docker compose up -d otel-lgtm` (ou `docker compose --profile <fluxo> up -d`, que o inclui).
2. Espere o container ficar pronto: `docker compose logs -f otel-lgtm` até aparecer `The OpenTelemetry collector and the Grafana LGTM stack are up and running.`
3. Abra <http://localhost:3001>. A imagem libera acesso anônimo como Admin, então não há login; o usuário `admin` / `admin` também existe.
4. Em **Explore**, escolha a fonte: **Tempo** para traces, **Prometheus** para métricas e **Loki** para logs.

Um serviço manda telemetria para cá com `OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-lgtm:4318` dentro da rede do Compose, ou `http://localhost:4318` de fora dela.

Para parar: `docker compose down`. Os dados ficam só dentro do container e somem com ele.

## Demonstração com os serviços-exemplo

O profile `examples` sobe os três serviços-exemplo junto com o `otel-lgtm`. Cada um é construído pelo `Dockerfile` do próprio diretório, roda sem root e exporta traces, métricas e logs por OTLP para o `otel-lgtm` (`OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-lgtm:4318`), com `OTEL_SERVICE_NAME` igual ao nome do diretório (ADR-0009).

| Serviço          | Porta no host | Porta no container | `mem_limit` |
| ---------------- | ------------- | ------------------ | ----------- |
| `go-example`     | `8081`        | `8080`             | `128m`      |
| `python-example` | `8082`        | `8000`             | `256m`      |
| `java-example`   | `8083`        | `8080`             | `512m`      |

Com o `otel-lgtm`, o profile soma 2,38 GB dos 10 GB do orçamento. O healthcheck de cada exemplo chama `/readyz` de dentro do container, e esse caminho fica fora de trace, métricas e log de acesso.

1. Suba o profile: `docker compose --profile examples up -d --build`. A primeira construção baixa as dependências de cada linguagem e leva alguns minutos.
2. Espere os quatro containers ficarem `healthy`: `docker compose --profile examples ps`.
3. Faça uma requisição a cada exemplo, uma com nome e outra com nome em branco (`422` `example.blank-name`):

   ```sh
   for port in 8081 8082 8083; do
     curl -s "http://localhost:$port/greetings?name=Ana"; echo
     curl -s "http://localhost:$port/greetings?name=%20"; echo
   done
   ```

   Guarde o `traceId` de um dos Problemas: é o mesmo id do trace e do log daquela requisição.

4. Abra o Grafana em `http://localhost:3001` e vá em **Explore**:
   - **Trace:** fonte **Tempo**, aba **Search**, `Service Name` igual a `go-example`, `python-example` ou `java-example`; aparece o span `GET /greetings`. Para achar o do Problema, cole o `traceId` na aba **TraceQL**.
   - **Métrica:** fonte **Prometheus**, consulta `sum by (job, http_route, http_response_status_code) (http_server_request_duration_seconds_count)`; cada exemplo aparece como `job`, com a rota `/greetings` e os status `200` e `422`. A métrica chega em até um minuto, o intervalo de exportação.
   - **Log:** fonte **Loki**, consulta `{service_name="go-example"}` (ou outro exemplo); a linha de log de acesso da requisição traz o mesmo `trace_id` do trace.

5. Para parar: `docker compose --profile examples down`.

## Profile `catalog`

O profile `catalog` sobe o catálogo de futebol (§4): o Postgres, o Redis, o serviço `catalog` e o `web`, junto com o `otel-lgtm`.

| Serviço    | Porta no host | Porta no container | `mem_limit` |
| ---------- | ------------- | ------------------ | ----------- |
| `postgres` | —             | `5432`             | `256m`      |
| `redis`    | —             | `6379`             | `128m`      |
| `catalog`  | `8084`        | `8080`             | `512m`      |
| `web`      | `3000`        | `3000`             | `256m`      |

Com o `otel-lgtm`, o profile soma 2,63 GB dos 10 GB do orçamento.

- O Postgres roda o [`postgres-init.sql`](../services/catalog/compose/postgres-init.sql) do `catalog` na primeira inicialização: ele cria o papel `catalog` e o database `catalog`, dono dele. O data dir do Postgres fica num `tmpfs`, então o banco nasce vazio e roda o script a cada container novo, inclusive no recriado pelo `docker compose up`, que de outro modo herdaria o volume anônimo da imagem e pularia o script.
- O `catalog` só fica `healthy` quando o `/readyz` responde, e o `/readyz` só fica pronto com o Postgres alcançável. As tabelas vêm das migrações Flyway de `services/catalog/src/main/resources/db/migration`, aplicadas na subida; o serviço não cria tabela fora delas.
- A porta de gestão do Spring (`8081`) não é publicada.
- O `web` lê o catálogo em `CATALOG_API_URL` (no Compose, `http://catalog:8080`) e só sobe depois de o `catalog` ficar `healthy`. Fora do Compose, sem a variável, ele lê `http://127.0.0.1:8084`.
- As chamadas ao football-data.org passam pelo token bucket da chave no Redis, compartilhado entre réplicas: 10 por minuto (`football-data.quota.per-minute`). Sem ficha, a Sincronização espera até `football-data.quota.max-wait` (padrão `PT2M`, sempre maior que um minuto); estourado o prazo, a Competição fica `FAILED` com `quota-wait-exceeded`. Um `429` da Fonte esvazia o bucket até o `Retry-After` dela, ou por um minuto sem ele. Com o Redis fora do ar, a Competição fica `FAILED` com `token-bucket-unreachable`, sem chamada à Fonte. O Redis não persiste nada: o bucket recomeça cheio a cada container novo (ADR-0022).
- A Sincronização lê as Competições do football-data.org com a chave da variável `FOOTBALL_DATA_API_KEY` do shell que roda o `docker compose`. Sem ela o `catalog` sobe do mesmo jeito, e cada Competição da Sincronização fica `FAILED` com `missing-credentials`, sem chamada à Fonte. A chave nunca entra no repositório (ADR-0021).

1. Suba o profile: `docker compose --profile catalog up -d --build`.
2. Espere os containers ficarem `healthy`: `docker compose --profile catalog ps`.
3. Liste as Competições: `curl -s "http://localhost:8084/competitions?offset=0&limit=50"`. O contrato está em [`contracts/catalog/openapi.yaml`](../contracts/catalog/openapi.yaml).
4. Abra as telas do catálogo em `http://localhost:3000/competitions`.
5. Para parar: `docker compose --profile catalog down`.

## Profile `ingestion`

O profile `ingestion` sobe tudo o do `catalog` mais o serviço `ingestion` (§5), que guarda os Lotes de Ingestão do StatsBomb Open Data.

| Serviço     | Porta no host | Porta no container | `mem_limit` |
| ----------- | ------------- | ------------------ | ----------- |
| `ingestion` | —             | `8000` e `8001`    | `256m`      |

- O `ingestion` não publica nenhuma porta: o §1.2.1 dos termos do StatsBomb proíbe fornecer os dados a terceiros, então a API de leitura (`http://ingestion:8000`) e a porta de gestão (`http://ingestion:8001`, `MANAGEMENT_PORT`) só existem na rede interna do Compose. O `scripts/repo-invariants` reprova porta publicada nele.
- O Postgres roda também o [`postgres-init.sql`](../services/ingestion/compose/postgres-init.sql) do `ingestion`, que cria o papel e o database `ingestion`. O serviço aplica na subida as migrações de `services/ingestion/src/ingestion/persistence/migrations` e só fica `healthy` com o Postgres alcançável.
- O `catalog` consome o tópico `ingestion.batch.ingested` do Kafka (`SPRING_KAFKA_BOOTSTRAP_SERVERS`) e lê os Dados Brutos de cada Partida pela API de leitura do `ingestion` (`INGESTION_API_BASE_URL`), para ligar a Partida ao catálogo. A Competição e a Temporada de cada edição vêm do mapa `match-link.editions` do [`application.yaml`](../services/catalog/src/main/resources/application.yaml) do `catalog`, e a Competição precisa ter vindo de uma Sincronização. No profile `catalog`, sem o Kafka, o consumidor só tenta reconectar, a cada 10 s no máximo.
- O commit do Open Data e as edições ingeridas vêm do [`default_config.toml`](../services/ingestion/src/ingestion/default_config.toml), ou do arquivo em `INGESTION_CONFIG_FILE`. Commit ausente ou edição repetida impedem a subida. O Open Data é lido de `raw.githubusercontent.com`, ou da URL em `OPEN_DATA_URL`.

1. Suba o profile: `docker compose --profile ingestion up -d --build`.
2. Liste os Lotes de Ingestão de dentro da rede: `docker compose exec ingestion python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:8000/batches').read().decode())"`. O contrato está em [`contracts/ingestion/openapi.yaml`](../contracts/ingestion/openapi.yaml).
3. Planeje os Lotes de Ingestão de uma edição pela porta de gestão (sem `competition` e `season`, de todas): `docker compose exec ingestion python -c "import urllib.request; print(urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:8001/plans?competition=43&season=106', method='POST')).read().decode())"`. A resposta `202` traz os lotes criados e os que já existiam no commit; replanejar no mesmo commit não cria lote.
4. Para parar: `docker compose --profile ingestion down`.

## Profile `live`

O profile `live` sobe tudo o do `ingestion` mais a Cassandra e o serviço `live` (§6), que reproduz a Partida. Ele cria o Replay, publica no Kafka os eventos da Partida no ritmo em que aconteceram, grava-os na Cassandra, entrega cada um a quem assiste por WebSocket, obedece aos comandos do espectador e devolve o estado do Replay, os eventos gravados e o Placar em qualquer um deles.

| Serviço     | Porta no host | Porta no container | `mem_limit` |
| ----------- | ------------- | ------------------ | ----------- |
| `cassandra` | —             | `9042`             | `1536m`     |
| `live`      | `8085`        | `8080`             | `512m`      |
| `live`      | —             | `8081` (gestão)    | —           |

Com o `otel-lgtm`, o profile soma 6,38 GB dos 10 GB do orçamento.

- O `live` e o `web` só publicam em `127.0.0.1`, e do `live` só a porta da API: os termos do StatsBomb proíbem fornecer os dados a terceiros (ADR-0033). O `scripts/repo-invariants` lê o que o próprio Compose resolve e reprova outro endereço, outra porta do container, `network_mode`, rede que não seja a bridge do próprio Compose e serviço que divida a rede do `live`. O `ingestion` segue a mesma regra, sem poder publicar nenhuma porta.
- O navegador fala direto com o `live`, no endereço que o `web` lê em `LIVE_API_URL` (no Compose e sem a variável, `http://localhost:8085`). A página da Partida só mostra "Assistir ao Replay" se o `live` responde nesse endereço que ela pode ser reproduzida; nos profiles sem o `live`, o botão não aparece.
- O `/readyz` do `live` depende só da Cassandra (`CASSANDRA_HOSTS`, hosts separados por vírgula): com ela fora, responde `503` `common.dependency-unavailable`, e o `/livez` continua `200`. O serviço sobe sem ela e se conecta quando ela volta.
- Na primeira conexão, o `live` cria o keyspace `live` e aplica as migrações de `services/live/internal/adapter/cassandra/migrations`. Cada Replay expira 24 h depois de criado.
- Para criar um Replay, o `live` lê as referências da Partida na porta de gestão do `catalog` (`CATALOG_MANAGEMENT_BASE_URL`) e os eventos e o Quadro 360 no `ingestion` (`INGESTION_API_BASE_URL`). Com um deles fora, responde `503` e não cria o Replay.
- O Replay nasce `PAUSED` e só publica com alguém conectado a `GET /replays/{id}/stream`, por WebSocket. Sem ninguém, pausa e continua de onde parou quando alguém volta. Depois de 10 minutos sem ninguém, vai a `ENDED`. A variável opcional `REPLAY_ABANDONED_AFTER` muda esse prazo, com uma duração como `5s` ou `10m`; um valor inválido impede a subida.
- O espectador comanda o Replay com `POST /replays/{id}/pause`, `/resume`, `/speed` e `/end`. A pausa pedida só termina por comando, `/resume` ou `/end`, mesmo que alguém se reconecte ou o serviço reinicie. Depois de 10 minutos sem ninguém, o Replay vai a `ENDED`, com qualquer das duas pausas. De que ponto da Partida o Replay continua está em `ReplayState`, no contrato. Um Replay `COMPLETED` ou `ENDED` responde `409` `live.replay-not-active`. Um comando que não se confirma em 3 s, por exemplo com a Cassandra fora, responde `503` e ainda pode valer. Com o Kafka fora, os comandos continuam funcionando. Quais eventos ainda podem chegar depois de uma mudança de estado está em `ReplayStateChange`, no contrato.
- O `live` aceita 10 Replays ativos (`PLAYING` ou `PAUSED`), contando os que estão sendo criados, ou quantos a variável opcional `REPLAY_MAX_ACTIVE` disser: um número inteiro a partir de 1, e um valor inválido impede a subida. Acima do teto, `POST /replays` responde `429` `live.too-many-replays`. Ao subir, o serviço refaz a contagem da Cassandra e retoma todos os Replays ativos, mesmo acima do teto; os novos esperam abrir vaga.
- O WebSocket exige a origem de `WEB_ORIGIN`. Mandar uma mensagem por ele fecha a conexão. O navegador que não acompanha o ritmo é desconectado e volta com `?after=<index>`, o maior `index` que tem sem lacuna antes. O que some sem fechar a conexão deixa de contar em até 25 s.
- Com alguém assistindo, o `live` publica os eventos no tópico `live.match.events` do Kafka (`KAFKA_BOOTSTRAP_SERVERS`, separados por vírgula). A chave é o id do Replay, e o `index` vai no header `index`. O próprio serviço cria o tópico, com 3 partições, retenção de 24 h e segmentos de 1 h. Com o Kafka fora, o Replay espera no ponto em que está e continua quando ele volta; o `/readyz` não muda.
- A posição do Replay é gravada na Cassandra depois que o Kafka confirma cada evento. Ao subir, o `live` retoma os Replays `PLAYING` e `PAUSED` dessa posição, quando alguém volta a assistir, e pode repetir um evento. O prazo de 10 minutos recomeça.
- O mesmo serviço consome o tópico, como o grupo `live-match-event-store`: valida cada evento contra `contracts/live/match-event.schema.json`, grava-o na tabela `live.match_events` até o Replay expirar e só então confirma o offset. O evento repetido regrava a mesma linha. Depois de uma queda, volta a consumir em cerca de 10 s, quando o Kafka encerra a sessão anterior.
- Um evento que falha não segura os outros. O consumidor tenta gravá-lo uma vez, por até 10 s, e o passa ao tópico seguinte; o offset só é confirmado depois que o Kafka aceita a cópia:

  | Tópico                           | Grupo                              | Espera desde a falha | Se falhar de novo                |
  | -------------------------------- | ---------------------------------- | -------------------- | -------------------------------- |
  | `live.match.events`              | `live-match-event-store`           | —                    | `live.match.events.retry-1s`     |
  | `live.match.events.retry-1s`     | `live-match-event-store-retry-1s`  | 1 s                  | `live.match.events.retry-10s`    |
  | `live.match.events.retry-10s`    | `live-match-event-store-retry-10s` | 10 s                 | `live.match.events.retry-60s`    |
  | `live.match.events.retry-60s`    | `live-match-event-store-retry-60s` | 60 s                 | `live.match.events.dead-letters` |
  | `live.match.events.dead-letters` | —                                  | —                    | —                                |

  A espera é a mínima: cada tópico trata uma mensagem por vez. O evento atrasado entra no Placar e chega a quem assiste quando é gravado.
- Uma mensagem fora do schema vai direto a `live.match.events.dead-letters` (a DLQ), sem retry, e as seguintes continuam. O tópico principal aceita mensagens de até 2 MiB menos 1 KiB, para que os headers da falha caibam nos 2 MiB dos outros. O limite do `live` é de 2 MiB já descompactada: uma mensagem maior, que o `live` não publica, não entra na DLQ e segura o tópico em que está.
- A mensagem que falhou mantém a chave, o valor e o header `index` como chegaram, e segue no mesmo trace. O header `published-at` traz o instante da primeira publicação, em milissegundos desde 1970. O header `failure-cause` traz a causa (`outside-schema`, `dependency-unavailable` ou `unexpected`), o `attempts`, quantas vezes ela foi tentada, e o timestamp da mensagem é o instante da última falha.
- O próprio serviço cria os tópicos de retry e a DLQ na primeira falha, com 3 partições, retenção de 7 dias e segmentos de 1 h. O Kafka só apaga segmentos inteiros, então a mensagem sai da DLQ em cerca de 7 dias e 1 h.
- Com a Cassandra fora por mais tempo que os retries, cerca de 71 s, os eventos já publicados vão à DLQ com a causa `dependency-unavailable` e ficam fora do Placar. O comando da DLQ, abaixo, os devolve ao tópico principal. Com o Kafka fora, a mensagem que falhou espera, sem confirmar o offset, até ele aceitar a cópia.
- A porta de gestão (`8081`) não é publicada e só tem o comando que reprocessa a DLQ. Ela só atende `localhost:8081` e `127.0.0.1:8081`, de dentro do container, e recusa toda requisição com `Origin`.
- Corrigida a causa, o comando devolve ao tópico principal os eventos da DLQ. Sem parâmetro, os de todos os Replays; com `?replay=<id>`, os de um só:

  ```sh
  docker compose exec live wget -q -O - --post-data '' 'http://127.0.0.1:8081/dead-letters/reprocessing'
  docker compose exec live wget -q -O - --post-data '' 'http://127.0.0.1:8081/dead-letters/reprocessing?replay=<id>'
  ```

  Ele lê o que a DLQ guarda no instante em que começa, considera cada par de Replay e `index` uma vez e responde quando termina: `republished` (voltaram ao tópico principal), `alreadyStored` (já estavam gravados), `expired` (o Replay não existe mais) e `unreadable` (mensagens sem Replay ou `index` legível). A mensagem continua na DLQ até expirar, e rodar de novo é inofensivo.
- Só roda um reprocessamento por vez: o segundo recebe `409` `live.reprocessing-in-progress`. Se o Kafka ou a Cassandra param no meio, ou se o serviço é parado, o comando para e responde `503` `common.dependency-unavailable` com as quatro contagens até ali. Mais um evento pode ter voltado; rode de novo. O `wget` do container mostra só o status de um erro; as contagens saem também no log do `live`.
- O evento devolvido leva a chave, o valor, o `index` e o trace de antes, sem os headers da falha. Ele conta como publicado de novo: a métrica de atraso mede o serviço, não o tempo até o comando. O instante original continua no `published-at` da mensagem na DLQ.
- Métricas do consumidor:
  - `live.match.events.consumed` conta os eventos por `outcome`: `stored`, `repeated` ou `expired`, este de Replay que já expirou. Um evento que a Cassandra gravou sem responder a tempo conta como `repeated` quando o retry o grava de novo.
  - `live.match.events.retried` conta os que falharam e foram a um retry, por `topic`, o nome do tópico de retry.
  - `live.match.events.dead.lettered` conta as mensagens que foram à DLQ, por `cause`.
  - `live.match.events.delivery.duration` mede, em segundos, o atraso entre a primeira publicação e a entrega de cada evento ao vivo a cada conexão, com a espera dos retries incluída; o que o navegador recupera ao se conectar, e o que o `live` acha ao reler a Cassandra, não entram. O trace da publicação segue nos headers até a gravação e a entrega.
- A métrica `live.replays.current.count` traz quantos Replays não expirados há em cada `state`, e só aparece depois que a Cassandra responde pela primeira vez.
- Quem assiste é avisado quando faltam eventos: a fotografia inicial e cada mensagem `GAP` do WebSocket trazem quantos foram publicados há 5 s ou mais e ainda não estão gravados. A variável opcional `REPLAY_GAP_AFTER` muda esse prazo. Um evento publicado de novo mantém o instante da primeira publicação, mas um reinício do serviço recomeça a contagem. Enquanto falta algum, o `live` relê a Cassandra a cada 10 s e entrega o que ela gravou sem responder.
- Quando o Replay chega a `COMPLETED` e tem todos os eventos gravados, o `live` compara o Placar com o Resultado, que lê na API pública do `catalog` (`CATALOG_API_BASE_URL`): tempo normal mais prorrogação, e a disputa à parte. Com eventos faltando, compara o que há 90 s depois do fim, prazo que a variável opcional `REPLAY_CHECK_AFTER` muda, e de novo a cada evento gravado depois. Se diverge, o log traz um aviso com o id da Partida, o Placar e o Resultado; se um evento atrasado o corrige, traz outra linha. Um Replay `ENDED` e uma Partida sem Resultado não são conferidos. Com o `catalog` fora, a conferência espera. Um reinício do serviço confere de novo os Replays `COMPLETED` que não expiraram.
- `CATALOG_API_BASE_URL` é opcional: sem ela, o serviço sobe, avisa no log e não confere nenhum Placar. `REPLAY_GAP_AFTER` e `REPLAY_CHECK_AFTER` aceitam uma duração como `5s` ou `2m`. Um valor inválido em qualquer das três impede a subida.
- Métricas da lacuna e da conferência:
  - `live.match.events.missing` traz quantos eventos faltam agora, somados todos os Replays.
  - `live.scoreboard.divergences.current` traz quantos Replays divergem do Resultado agora, por `match`, o id da Partida. A Partida em que nenhum diverge não aparece.
- O `live` só atende os endereços de `LIVE_HOSTS` e, do navegador, só a origem de `WEB_ORIGIN`. Por isso, abra o `web` em `http://localhost:3000`, e não em `http://127.0.0.1:3000`.

1. Suba o profile: `docker compose --profile live up -d --build --wait`. A Cassandra leva cerca de um minuto para ficar `healthy`.
2. Confira a prontidão: `curl -i http://localhost:8085/readyz`.
3. Com uma Partida ligada (veja o profile `ingestion`), crie um Replay: `curl -i -H 'Content-Type: application/json' -d '{"match": "<id da Partida no catálogo>", "speed": 30}' http://localhost:8085/replays`. A velocidade pode ser `1`, `2`, `5`, `10` ou `30`; sem ela, é `1`. O contrato está em [`contracts/live/openapi.yaml`](../contracts/live/openapi.yaml).
4. Assista ao Replay, que só anda enquanto isto roda: `bun -e 'new WebSocket("ws://localhost:8085/replays/<id>/stream", { headers: { Origin: "http://localhost:3000" } }).onmessage = ({ data }) => console.log(data)'`.
5. Comande o Replay: `curl -X POST http://localhost:8085/replays/<id>/pause`, e do mesmo jeito `/resume` e `/end`. Para mudar a velocidade: `curl -H 'Content-Type: application/json' -d '{"speed": 5}' http://localhost:8085/replays/<id>/speed`.
6. Leia os eventos já gravados e o Placar em um deles: `curl 'http://localhost:8085/replays/<id>/events?from=1&limit=50'` e `curl 'http://localhost:8085/replays/<id>/scoreboard?index=50'`.
7. Para parar: `docker compose --profile live down -v`. O `-v` apaga o volume anônimo da Cassandra.

## Imagens dos testes de integração

Os testes de integração leem a `image` de cada container do `compose.yaml`, sem imagem literal no código. O Postgres é o dos profiles `examples`, `catalog`, `ingestion` e `live`, e a Cassandra, a do `live`. A imagem que só um teste usa, como a base em que os testes do `go-example` e do `live` copiam o binário (`go-example-runtime`) e o WireMock que faz o papel do football-data.org nos testes do `catalog` e o da API do catálogo no E2E do `web` (`wiremock`), fica no profile `test-images`, que não se sobe.

## E2E da cadeia

`bun run --cwd web test:e2e:chain` sobe o profile `live` inteiro e, no navegador, assiste ao Replay de uma Partida sintética. Vê um gol mudar o Placar, volta a antes dele, retorna ao vivo e chega ao fim sem lacuna. Roda na suíte noturna (`nightly.yml`), não no PR, e leva cerca de 2 minutos com as imagens já construídas.

- Precisa das portas `3000`, `8084` e `8085` livres e do Chromium do Playwright: `bun run --cwd web playwright install chromium`.
- O [`compose.overlay.yaml`](../web/e2e-chain/compose.overlay.yaml) se soma ao `compose.yaml`. Ele sobe o `wiremock` no lugar do football-data.org e do Open Data, aponta o `catalog` e o `ingestion` para ele e deixa o `otel-lgtm` de fora.
- As respostas do `wiremock` ficam em `web/e2e-chain/wiremock`, com nomes e ids inventados. Nenhum dado real entra ali.
- O projeto do Compose é `ren-football-chain`, separado do ambiente local. O comando apaga o que sobrou de uma execução anterior e, no fim, os containers e os volumes desta, também quando falha ou é interrompido.
- Se algo falha, ele sai com `1` depois de imprimir os logs e o estado de todos os containers. A falha vem no fim da saída.
