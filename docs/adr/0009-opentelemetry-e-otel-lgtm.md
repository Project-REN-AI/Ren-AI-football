---
status: accepted
date: 2026-12-03
---

# Todo serviço emite traces, métricas e logs por OpenTelemetry; localmente, `grafana/otel-lgtm`

Todo serviço do Scout nasce instrumentado com OpenTelemetry: propagação W3C `traceparent`, exportação OTLP e `service.name` igual ao nome do diretório do serviço. A instrumentação usa o que cada linguagem já traz pronto: Micrometer Tracing com a ponte OTel no Spring, `opentelemetry-instrumentation-fastapi`, `otelhttp` no Go e `@vercel/otel` no lado servidor do Next.js. Sem endpoint OTLP configurado, o exporter fica desligado e o serviço sobe igual.

- **Logs:** uma linha JSON por evento no stdout, com `timestamp` (RFC 3339 em UTC), `level`, `message`, `service`, `trace_id`, `span_id` e atributos, nos nomes do modelo de logs do OTel. Os logs também vão ao backend pelo log bridge OTLP. Nunca vão para o log corpo de requisição, segredo ou resposta inteira de LLM (C04).
- **Métricas:** só RED de HTTP (`http.server.request.duration`, por template de rota e status, nunca pelo caminho cru) e as de runtime de cada linguagem.
- **Amostragem:** `parentbased_always_on`, trocável por `OTEL_TRACES_SAMPLER` sem mudar código.
- **Correlação:** o `traceId` de todo Problema ([ADR-0008](0008-problem-details-com-codigo-de-problema.md)) é o `trace_id` do log da mesma requisição.
- **Backend local:** `grafana/otel-lgtm` (Collector, Tempo, Loki, Prometheus e Grafana num container) entra em todo profile do Compose, com `mem_limit` dentro do orçamento da C02.

## Considered Options

- **Agentes de instrumentação automática (javaagent, `opentelemetry-instrument`).** Recusado: o que é instrumentado ficaria fora do código e dos testes.
- **Só métricas Prometheus no M0.** Recusado: sem trace desde o primeiro serviço, a correlação entre erro e log nasce tarde e cara.
- **Jaeger mais Prometheus.** Recusado: dois containers e nenhum lugar para os logs.
- **Só o Collector com exporter de console.** Recusado: sem UI, ninguém olha, e o §14 teria de trocar a stack.

## Consequences

- Ao custo de 1 a 1,5 GB, `grafana/otel-lgtm` ocupa parte dos 10 GB de cada profile. Se um profile não couber, quem resolve é o domínio que o apertou.
- SLOs, alertas, amostragem de produção e instrumentação no navegador ficam para o §14.
