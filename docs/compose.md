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
