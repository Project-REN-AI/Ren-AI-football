# Serviços-exemplo e observabilidade

Os três serviços-exemplo (Go, Python, Java) respondem `/greetings` e exportam traces, métricas e logs ao `otel-lgtm`, visíveis no Grafana.

## Sub-features

- `ex-greet` `GET /greetings?name=Ana` responde 200 nos três.
- `ex-blank` nome em branco responde 422 Problem `example.blank-name` com `traceId`.
- `obs-trace` o `traceId` do Problem aparece no Tempo e no log do Loki.

## How to get to it (user POV)

- `docker compose --profile examples up -d --build`; portas 8081 (Go), 8082 (Python), 8083 (Java); Grafana em `http://localhost:3001`.

## Driving it with curl + Grafana (modo B)

Preconditions: quatro containers `healthy` em `docker compose --profile examples ps`.

- **Saudação.** `for p in 8081 8082 8083; do curl -s "http://localhost:$p/greetings?name=Ana"; done`. Três respostas 200.
- **Em branco.** `curl -s "http://localhost:8081/greetings?name=%20"`. 422 com `code` `example.blank-name` e `traceId`.
- **Trace.** Grafana → Explore → Tempo → TraceQL com o `traceId`. Span `GET /greetings`.
- **Prova.** Corpos das respostas e screenshot do Grafana (Playwright em `http://localhost:3001`, acesso anônimo).

## Gotchas

- Métricas chegam em até um minuto (intervalo de exportação); espere por polling.
- `/readyz` fica fora da telemetria; não o use para gerar trace.
- Só verificável com Docker.
