# Compose local

O `compose.yaml` da raiz sobe o Scout na máquina. Cada serviço declara `mem_limit`, e a soma de cada profile cabe nos 10 GB da restrição C02; o CI confere isso com `bun scripts/compose-budget/main.ts .`.

## Observabilidade: `otel-lgtm`

O serviço `otel-lgtm` (imagem `grafana/otel-lgtm`: Collector, Tempo, Loki, Prometheus e Grafana num container só) não tem profile, então sobe junto com qualquer profile (ADR-0009). Ele reserva 1,5 GB do orçamento de cada profile.

| Porta  | Para quê      |
| ------ | ------------- |
| `3000` | UI do Grafana |
| `4317` | OTLP gRPC     |
| `4318` | OTLP HTTP     |

As portas escutam só em `127.0.0.1`.

### Abrir o Grafana

1. Suba o serviço: `docker compose up -d otel-lgtm` (ou `docker compose --profile <profile> up -d`, que o inclui).
2. Espere o container ficar pronto: `docker compose logs -f otel-lgtm` até aparecer `The OpenTelemetry collector and the Grafana LGTM stack are up and running.`
3. Abra <http://localhost:3000>. O login é `admin` / `admin`.
4. Em **Explore**, escolha a fonte: **Tempo** para traces, **Prometheus** para métricas e **Loki** para logs.

Um serviço manda telemetria para cá com `OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-lgtm:4318` dentro da rede do Compose, ou `http://localhost:4318` de fora dela.

Para parar: `docker compose down`. Os dados ficam só dentro do container e somem com ele.
