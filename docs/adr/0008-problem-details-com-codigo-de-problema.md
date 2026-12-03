---
status: accepted
date: 2026-12-03
---

# Erros entre serviços são Problem Details identificados por um Código de Problema

Toda resposta de erro HTTP de um serviço do Scout é um **Problema**: Problem Details (RFC 9457), com `Content-Type: application/problem+json`. A identidade de máquina é o **Código de Problema** (membro de extensão `code`), não o `type`. As quatro linguagens seguem o mesmo contrato, versionado em `contracts/problem/`, e cada serviço o implementa com o recurso do próprio framework, sem biblioteca compartilhada.

- **Formato do código:** `<domínio>.<kebab-case>`. O prefixo é o domínio do `requisitos.md` em inglês (`catalog.match-not-found`), não o nome do serviço. Os genéricos ficam em `common.`: `internal-error`, `invalid-request`, `not-found`, `method-not-allowed`, `rate-limited`, `dependency-unavailable`.
- **`type` é função de `code`:** `https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/<code>.md`. A base fica numa constante única por serviço.
- **Membros:** `type`, `title`, `status`, `detail`, `code`, `traceId` e `instance` (caminho da requisição sem query string). `errors: [{ "pointer", "detail" }]` só no `400`. `title` e `detail` são em inglês, para quem desenvolve; a tela traduz pelo `code`. Um `500` nunca leva mensagem de exceção, stack ou SQL.
- **Status:** `400` para requisição malformada ou com campo inválido, `404`, `405`, `409` para conflito, `422` para regra de domínio violada por requisição bem-formada, `429` com `Retry-After`, `503` para dependência fora do ar, `500` para o resto. Rota desconhecida e método não permitido também respondem com um Problema.
- **Registro:** `contracts/problem/codes.yaml` lista cada código com status e title, e cada código tem `docs/problems/<code>.md`. Depois de entrar na `develop`, um código não muda de significado nem de status e não é apagado: ganha `deprecated: true`.
- **Camadas:** o `domain` produz **Erros de Domínio** que carregam só o código e dados. Um único mapeador no adapter HTTP os traduz para um Problema; o que não tem mapeamento vira `common.internal-error`.
- **Transporte:** o código é o mesmo em qualquer transporte. O mapeamento para gRPC e para a DLQ fica para o primeiro domínio que os trouxer.

## Considered Options

- **Só `type` como identidade.** Recusado: o cliente faria `switch` sobre uma URL que muda se o repositório trocar de host.
- **Só `code`, com `type` em `about:blank`.** Recusado: perde o link do erro para a explicação, que o RFC recomenda.
- **Biblioteca compartilhada por linguagem.** Recusado por ora: exigiria módulos Maven, workspace do uv e workspace do Go para algumas dezenas de linhas. Volta à mesa se a duplicação doer.
- **`422` para erro de validação, como o FastAPI faz por padrão.** Recusado: o Spring usa `400`, e o `422` fica reservado para a regra de domínio, o que distingue "pedido mal escrito" de "pedido recusado pelo negócio".

## Consequences

- O handler padrão de validação do FastAPI é sobrescrito para responder `400` com `errors[]`.
- O CI verifica o contrato em três lugares: um teste de contrato por serviço que valida `400`, `404` e `500` contra `contracts/problem/schema.json`; um script que compara `codes.yaml` com a `develop` e com os códigos usados no código; e o teste de arquitetura, que proíbe montar resposta de erro fora do mapeador.
- Todo serviço declara `contracts/problem` no `dependsOn` do `service.json` ([ADR-0006](0006-servicos-afetados-por-manifesto.md)).
