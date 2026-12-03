---
domain: 2
title: "Contrato de erro e observabilidade básica"
milestone: M0
status: ready-for-agent
date: 2026-12-03
adrs:
  - docs/adr/0008-problem-details-com-codigo-de-problema.md
  - docs/adr/0009-opentelemetry-e-otel-lgtm.md
assumes:
  - .scratch/fundacao-e-ci/spec.md
---

# Spec §2 — Contrato de erro e observabilidade básica

Cobre o §2 do `requisitos.md`. Pressupõe a fundação do §1 (`.scratch/fundacao-e-ci/spec.md`): monorepo, **Serviços Afetados** por `service.json`, CI em camadas e testes de arquitetura por linguagem. As decisões que alguém questionaria depois estão nos ADRs 0008 e 0009; esta spec aponta para eles em vez de repeti-los. Termos em negrito vêm do `GLOSSARY.md`.

## Problem Statement

O Scout vai ter serviços em quatro linguagens, escritos em boa parte por agentes, e hoje cada exemplo erra de um jeito: o de Go responde `400` em texto puro, o de Python responde `422` no formato do FastAPI, e o de Java nem tem HTTP. Nenhum deles emite log estruturado, métrica ou trace. Se isso não for resolvido agora:

- cada serviço novo inventa seu formato de erro, e o front-end e os outros serviços precisam de um parser por serviço;
- erro de cliente e erro de regra de negócio se confundem, e o mesmo caso recebe status diferente por linguagem;
- um `500` vaza stack, SQL ou mensagem interna para um repositório público;
- quando algo falha atravessando serviços, não há como ir do erro que o usuário viu ao log e ao trace que explicam a falha;
- um código de erro de que um cliente depende pode mudar ou sumir sem que ninguém perceba;
- e o que não é verificado por ferramenta não é seguido por agente.

## Solution

Todo erro HTTP de qualquer serviço é um **Problema** (Problem Details, RFC 9457) identificado por um **Código de Problema** estável, registrado num único lugar do repositório e com página de documentação própria (ADR-0008). O domínio de cada serviço só conhece **Erros de Domínio**; um mapeador único no adapter HTTP os converte em Problema, e o que escapa vira `common.internal-error` sem vazar nada.

Todo serviço nasce instrumentado com OpenTelemetry (ADR-0009): trace por requisição com propagação W3C, métricas RED de HTTP e de runtime, e log JSON no stdout com o mesmo `trace_id` que o Problema devolve em `traceId`. Localmente, o `grafana/otel-lgtm` mostra traces, métricas e logs numa UI só. Todo serviço também expõe `/livez` e `/readyz`.

Os três serviços-exemplo e o `web/` viram a implementação de referência, e o CI prova o contrato com testes na borda HTTP, um script de registro e os testes de arquitetura.

## User Stories

### Formato do Problema

1. Como consumidor de qualquer serviço, quero que toda resposta de erro tenha `Content-Type: application/problem+json`, para identificar um Problema sem olhar o corpo.
2. Como consumidor, quero sempre `type`, `title`, `status`, `detail`, `code`, `traceId` e `instance` no corpo, para escrever um parser só, válido para todos os serviços.
3. Como consumidor, quero decidir o que fazer pelo `code`, para que meu `switch` não quebre se o host da documentação mudar.
4. Como pessoa desenvolvedora, quero que o `type` seja uma URL que abre a página do código no repositório, para entender o erro sem ler o código do serviço.
5. Como mantenedor, quero que o `type` seja sempre função do `code`, com a base numa constante única por serviço, para que os dois nunca divirjam.
6. Como consumidor, quero que o `status` do corpo seja igual ao status HTTP da resposta, para não ter duas fontes de verdade.
7. Como consumidor, quero `title` e `detail` em inglês, voltados a quem desenvolve, para que o texto exibido ao torcedor venha da tradução do `code` no front-end.
8. Como mantenedor, quero que `instance` seja o caminho da requisição sem query string nem fragmento, para que um parâmetro sensível nunca volte no corpo de erro.
9. Como mantenedor, quero que um `500` nunca leve mensagem de exceção, stack, SQL nem nome de classe no `detail`, para não vazar o interior do serviço num repositório público.

### Status e códigos genéricos

10. Como consumidor, quero `400` com `common.invalid-request` para requisição malformada ou com campo inválido, para saber que o erro é meu e é corrigível.
11. Como consumidor, quero no `400` uma lista `errors` com um item por campo inválido, cada um com `detail` e um localizador (`pointer` em JSON Pointer para o corpo, `parameter` para query, path ou header), para corrigir todos os campos de uma vez.
12. Como consumidor, quero `422` com um código do domínio quando a requisição está bem-formada mas viola uma regra de negócio, para distinguir "pedido mal escrito" de "pedido recusado".
13. Como consumidor, quero `404` com `common.not-found` também para rota que não existe, para que o fallback do framework não fuja do contrato.
14. Como consumidor, quero `405` com `common.method-not-allowed` e o cabeçalho `Allow`, para que método errado também seja um Problema.
15. Como consumidor, quero `409` reservado para conflito de estado, para que o lock otimista do §12 já encontre o status pronto.
16. Como consumidor, quero `429` com `common.rate-limited` e `Retry-After`, para saber quando tentar de novo (§4, §10).
17. Como consumidor, quero `503` com `common.dependency-unavailable` quando uma dependência estiver fora do ar, para que o circuito aberto do §4 e do §10 tenha resposta definida.
18. Como consumidor, quero `500` com `common.internal-error` para qualquer erro não mapeado, para nunca receber a página de erro padrão do framework.

### Erro de Domínio e mapeador

19. Como agente de código, quero que o `domain` produza **Erros de Domínio** que carregam só o **Código de Problema** e dados, sem status nem tipo de HTTP, para que o domínio continue livre de framework.
20. Como agente de código, quero um único mapeador no adapter HTTP de cada serviço que traduza Erro de Domínio em Problema, para que o status seja decidido num lugar só.
21. Como mantenedor, quero que um Erro de Domínio sem mapeamento vire `500` `common.internal-error` e seja logado com o código original, para que a omissão apareça no log sem vazar para o cliente.
22. Como mantenedor, quero que o teste de arquitetura reprove resposta de erro montada fora do mapeador (`http.Error`, `HTTPException`, `ResponseEntity` de erro solto, `Response` de erro em route handler), para que o contrato não dependa de lembrar.
23. Como mantenedor, quero que o handler padrão de validação do FastAPI seja substituído para responder `400` com `errors`, para que Python se comporte como Java e Go.

### Registro de Códigos de Problema

24. Como mantenedor, quero um registro único de Códigos de Problema no repositório, com status e `title` de cada código, para ver todos os erros do Scout num lugar só.
25. Como agente de código, quero o formato `<domínio>.<kebab-case>`, com o domínio do `requisitos.md` em inglês, para que o código não mude quando um serviço for dividido ou renomeado.
26. Como agente de código, quero os genéricos em `common.` (`internal-error`, `invalid-request`, `not-found`, `method-not-allowed`, `rate-limited`, `dependency-unavailable`) já registrados, para não recriá-los em cada domínio.
27. Como pessoa desenvolvedora, quero uma página de documentação por código (o alvo do `type`), dizendo quando ocorre e o que o cliente deve fazer, para que o link do erro leve a uma explicação.
28. Como mantenedor, quero que o CI reprove código duplicado, fora do formato, sem página ou com página órfã, para que o registro não apodreça.
29. Como mantenedor, quero que o CI reprove código usado no código de um serviço e ausente do registro, para que nenhum erro novo entre sem documentação.
30. Como consumidor, quero que um código já na `develop` nunca seja apagado nem mude de status, e que o CI compare o registro com a `develop` para garantir isso, para que meu tratamento de erro não quebre em silêncio.
31. Como mantenedor, quero retirar um código marcando-o como obsoleto, com a página mantida, para que o histórico continue navegável.
32. Como mantenedor, quero que o `title` emitido por um serviço seja o do registro, para que o mesmo código não tenha dois títulos.
33. Como mantenedor, quero que todo serviço declare o contrato de Problema no `dependsOn` do `service.json`, para que mudar o schema ou o registro torne todos eles **Serviços Afetados** (ADR-0006).

### Traces

34. Como mantenedor, quero que todo serviço crie um span por requisição HTTP com a instrumentação pronta da sua linguagem, para ter trace sem escrever código de instrumentação.
35. Como mantenedor, quero propagação W3C `traceparent` na entrada e na saída de chamadas HTTP, para que um trace atravesse serviços.
36. Como mantenedor, quero o `service.name` igual ao nome do diretório do serviço, para que o trace e o log digam de onde vieram com o mesmo nome do CI.
37. Como mantenedor, quero que, sem endpoint OTLP configurado, o exporter fique desligado e o serviço suba normalmente, para que teste unitário e pre-push não precisem de Collector.
38. Como mantenedor, quero amostragem `parentbased_always_on` por padrão, trocável por variável de ambiente, para ver tudo localmente sem fechar a porta para a amostragem de produção do §14.
39. Como consumidor, quero que `traceId` no Problema seja o trace id da requisição, para mandá-lo a quem mantém o serviço e ir direto ao trace.

### Métricas

40. Como mantenedor, quero `http.server.request.duration` por método, template de rota e status em todo serviço, para ter taxa, erro e latência sem métrica escrita à mão.
41. Como mantenedor, quero a rota como template e nunca o caminho cru nas métricas, para que um id na URL não exploda a cardinalidade.
42. Como mantenedor, quero as métricas de runtime de cada linguagem (JVM, Python, Go, Node), para ver memória e GC dentro do orçamento da C02.

### Logs

43. Como mantenedor, quero que todo serviço logue uma linha JSON por evento no stdout, com `timestamp` (RFC 3339, UTC), `level`, `message`, `service`, `trace_id`, `span_id` e atributos, para que os logs das quatro linguagens se leiam igual.
44. Como mantenedor, quero `trace_id` e `span_id` preenchidos em todo log emitido dentro de uma requisição e iguais ao `traceId` do Problema, para ir do erro ao log em um passo.
45. Como mantenedor, quero os logs enviados também por OTLP ao backend, para pesquisá-los no Grafana ao lado do trace.
46. Como mantenedor, quero que um `500` gere exatamente um log de nível `error` com a causa completa, para que a causa que o Problema esconde fique registrada do lado de dentro.
47. Como mantenedor, quero que corpo de requisição, segredo, cabeçalho de autorização e resposta inteira de LLM nunca sejam logados, para cumprir a C04 e não vazar credencial.

### Saúde

48. Como mantenedor, quero `GET /livez` respondendo `200` enquanto o processo estiver vivo, para que o orquestrador saiba quando reiniciar.
49. Como mantenedor, quero `GET /readyz` respondendo `200` só com as dependências prontas, e `503` com um Problema quando não estiverem, para que o Compose e o §15 não mandem tráfego a um serviço que não atende.
50. Como mantenedor, quero `/livez` e `/readyz` fora do trace, do log de acesso e das métricas de rota, para que a sondagem não afogue o sinal.
51. Como mantenedor, quero o healthcheck do Compose usando `/readyz`, para que um serviço só conte como pronto quando de fato estiver.

### Backend local

52. Como mantenedor, quero o `grafana/otel-lgtm` em todo profile do Compose, com `mem_limit` declarado, para ver traces, métricas e logs sem montar a stack à mão e dentro dos 10 GB da C02.
53. Como mantenedor, quero os serviços do Compose apontando o OTLP para ele por variável de ambiente, para que a mesma imagem rode com ou sem backend.

### Serviços de referência

54. Como agente de código, quero os exemplos de Go, Python e Java com o mesmo `GET /greetings`, nome em branco virando `422` com um código de domínio e parâmetro ausente virando `400`, para copiar a referência da minha linguagem num serviço novo.
55. Como agente de código, quero o `java-example` com HTTP pelo `ProblemDetail` nativo do Spring, para que o Java prove o mesmo contrato que os outros.
56. Como mantenedor, quero os exemplos trocando o log padrão da linguagem pelo log JSON do contrato, para que nenhum exemplo ensine `print` ou `log.Fatal` em texto puro.

### Front-end

57. Como pessoa desenvolvedora do front-end, quero um parser tipado que transforma qualquer resposta de erro em Problema ou recusa o que não segue o contrato, para tratar erro de qualquer serviço do mesmo jeito.
58. Como torcedor, quero ver uma mensagem em português escolhida pelo `code`, com um texto genérico para código desconhecido, para nunca ver `detail` técnico em inglês na tela.
59. Como pessoa desenvolvedora do front-end, quero os route handlers do Next.js respondendo Problema pelo mesmo contrato, para que o `web/` não seja exceção.
60. Como mantenedor, quero o lado servidor do Next.js instrumentado com `@vercel/otel`, para que o trace comece no primeiro salto do Scout.

## Implementation Decisions

- **Contrato compartilhado:** um módulo de contrato fora dos serviços com o JSON Schema do Problema e o registro de Códigos de Problema (ADR-0008). Os serviços dependem dele pelo `dependsOn`; o teste de contrato de cada linguagem lê o schema dali, não uma cópia.
- **Schema do Problema:** `type` (URI), `title`, `status` (inteiro de 400 a 599), `detail`, `code` (`^[a-z][a-z0-9-]*\.[a-z][a-z0-9-]*$`), `traceId` (32 hex), `instance` (caminho absoluto, sem `?` nem `#`). `errors` é opcional, só no `400`: lista não vazia de itens com `detail` e exatamente um de `pointer` ou `parameter`. Membros extras são proibidos fora desses.
- **Registro:** cada entrada tem `code`, `status`, `title` e `deprecated` (opcional). O prefixo do código é um domínio do `requisitos.md` em inglês, `common` ou `example`, este último reservado aos serviços-exemplo.
- **Script do registro:** um script novo no workspace de scripts, no padrão dos existentes (CLI com `main.ts` e teste ao lado). Ele valida formato, unicidade, página por código, ausência de páginas órfãs, ausência de remoção ou de mudança de status contra a `develop`, e a presença no registro de todo código literal usado no código dos serviços. Roda na C1, no pre-push e na C4.
- **Mapeador por linguagem:**
  - Java: `@RestControllerAdvice` sobre o `ProblemDetail` do Spring, com `spring.mvc.problemdetails` ligado e os membros de extensão preenchidos.
  - Python: exception handlers do FastAPI para Erro de Domínio, para `RequestValidationError`, para `HTTPException` do Starlette (404 e 405) e para `Exception`.
  - Go: um pacote no adapter HTTP com um escritor de Problema e um middleware de recuperação de pânico; o 404 e o 405 do `ServeMux` são interceptados.
  - Next.js: um helper de resposta usado por todo route handler.
- **Erro de Domínio por linguagem:**
  - Java: exceção base `DomainError` com `ProblemCode`.
  - Python: exceção base `DomainError` com `code`.
  - Go: tipo `DomainError` com `Code()`, verificado por `errors.As`.
  - TypeScript: classe `DomainError`.
  - O nome de código vem do glossário.
- **Telemetria:** a instrumentação pronta de cada linguagem, listada no ADR-0009. A configuração é só por variáveis `OTEL_*` padrão (`OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_SERVICE_NAME`, `OTEL_TRACES_SAMPLER`). Sem endpoint, exporters desligados.
- **Log:** a biblioteca de log idiomática de cada linguagem, com encoder JSON e enriquecimento de `trace_id`/`span_id` pelo contexto ativo:
  - Java: Logback com encoder JSON e a ponte OTel;
  - Python: `logging` com formatter JSON e o handler OTel;
  - Go: `log/slog` com handler JSON e a ponte `otelslog`;
  - Node: um logger JSON com a mesma forma.
- **Saúde:** `/livez` e `/readyz` na raiz de todo serviço; no Spring, via Actuator mapeado para esses caminhos. Ficam excluídos da instrumentação de trace e de métricas e do log de acesso.
- **Compose:** um serviço `otel-lgtm` sem profile (sobe em todos) com `mem_limit`, portas da UI e do OTLP expostas, e os serviços apontando para ele. O orçamento de 10 GB continua verificado pelo `compose-budget`.
- **Exemplos:** os três expõem `GET /greetings?name=`. Sem `name`, a resposta é `400` `common.invalid-request` com `parameter: "name"`; nome em branco é `422` `example.blank-name`. O exemplo de Python troca o parâmetro de path por query para ficar igual aos outros.
- **Front-end:** um parser de Problema no `domain` do `web/` (sem framework), um catálogo de mensagens em português por `code` e um texto genérico de fallback.

## Testing Decisions

- **Bom teste:** exercita o comportamento visível na borda (status, cabeçalhos, corpo, linha de log, código de saída do CLI), nunca o interior do mapeador nem chamadas ao SDK do OTel.
- **Seam 1 — a borda HTTP de cada serviço, em processo:**
  - Ferramentas: `TestClient` no FastAPI, `httptest` sobre o handler no Go, `@SpringBootTest` com porta aleatória no Java, e route handler chamado com um `Request` no Next.js.
  - Cada teste manda um `traceparent` conhecido e verifica, numa só requisição:
    - o status;
    - o `Content-Type` `application/problem+json`;
    - o corpo válido contra o schema compartilhado;
    - `traceId` igual ao trace id enviado;
    - `instance` sem query string;
    - a linha de log JSON capturada do stdout, com o mesmo `trace_id`.
  - Casos mínimos por serviço: `400` com `errors`, `422` de domínio, `404` de rota inexistente, `405`, e `500` provocado sem vazar a mensagem, que gera um log `error` com a causa.
  - `/livez` e `/readyz` passam pela mesma seam, e o teste verifica também que eles não geram log de acesso.
  - Prior art: `test_greeting_api.py`, o teste de integração do `cmd` do Go e os testes do `web/`.
- **Seam 2 — CLI do script do registro sobre repositórios de fixture**, cobrindo cada regra de reprovação e o caso verde. Prior art: os testes de `compose-budget` e `affected-services`.
- **Seam 3 — testes de arquitetura existentes,** cada um com a regra de que resposta de erro só sai do mapeador e de que o `domain` não importa o SDK do OTel nem a biblioteca de log com ponte. Prior art: `ArchitectureTest`, o import-linter do Python, o `.go-arch-lint.yml` e `web/architecture`.
- **Parser do front-end:** teste unitário puro sobre corpos válidos, inválidos e de código desconhecido, como o `scoreboard.test.ts`.
- **Fora do PR:** o exporter OTLP real contra o `otel-lgtm` não é testado nesta spec; a seam 1 prova a correlação sem rede.

## Out of Scope

- Mapeamento do Código de Problema para gRPC (`google.rpc.Status`) e para cabeçalhos de mensagem na DLQ, e propagação de trace pelo Kafka: ficam para o primeiro domínio que trouxer gRPC ou Kafka (§6).
- Biblioteca compartilhada de Problema por linguagem (recusada no ADR-0008 por ora).
- `Accept-Language` e tradução de `title`/`detail` no servidor.
- Métricas de negócio e um contador por Código de Problema.
- SLOs, alertas, amostragem de produção, RUM no navegador e testes de caos (§14).
- Probes do Kubernetes (§15); aqui só o healthcheck do Compose.
- Autenticação e o `401`/`403` (§13).

## Further Notes

- **Decisões menores tomadas na escrita da spec, sem passar pelo grilling.** Vale conferir antes do `/to-tickets`:
  - o prefixo `example.`, reservado aos serviços-exemplo, que não são domínios do `requisitos.md`;
  - o localizador `parameter`, ao lado de `pointer` em `errors`, para erro de query e path, que o RFC 9457 não cobre por exemplo;
  - o exemplo de Python passando de parâmetro de path para query.
- A base da URL do `type` aponta para a `develop` no GitHub; se o Scout ganhar domínio público no §15, só a constante muda e o `code` continua o mesmo.
- O `grafana/otel-lgtm` consome de 1 a 1,5 GB de cada profile. O primeiro domínio cujo profile não couber decide o que fazer, por ADR.
