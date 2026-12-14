# Ren Football

Plataforma de inteligência para futebol, projeto de estudo e portfólio. O que ele faz está no [`README.md`](README.md).

A documentação que decide não fica aqui: `requisitos.md` (escopo, os 18 domínios e os marcos M0–M3 no frontmatter), `GLOSSARY.md` (linguagem do domínio), `docs/adr/` (decisões) e as specs antigas em `.scratch/<slug>/spec.md` moram no repositório `Project-REN-AI/Ren-AI-football-docs`, que só o grilling e o `/to-spec` anexam (ADR-0010). Spec nova é issue com label `spec` aqui. Os caminhos citados abaixo são desse repositório. O código nasce dela.

## Idioma

**Código em inglês, prosa fora do código em português.** Identificador, comentário, pacote, tabela, coluna, rota, campo JSON e mensagem de commit em inglês; README, spec, ADR, issue e corpo de PR em português. O nome de código de um conceito de domínio não se inventa no arquivo que está sendo escrito: é a linha `_Código_` da entrada dele no `GLOSSARY.md`.

## Comentários no código

O padrão é não comentar. Nome, tipo, teste e estrutura dizem o que o código faz;
se ele precisa de comentário para ser entendido, renomeie, extraia ou mude o tipo.

Comentário (sempre em inglês, curto, com termos da linha _Código_ do GLOSSARY.md)
só é permitido nestes casos:

1. Cabeçalho de licença SPDX.
2. Contrato de API pública: Javadoc, docstring, GoDoc ou TSDoc logo acima de símbolo
   exportado por módulo — o que garante e o que exige, não como faz.
3. Restrição externa que não controlamos (comportamento de biblioteca, plataforma,
   protocolo ou API de terceiro), com link para a issue ou doc externa.
4. Ponteiro para decisão: `// See ADR-NNNN`. O porquê mora no ADR,
   não no comentário; se o ADR não existe, crie-o.
5. `TODO(#<issue>)` com issue aberta. TODO sem issue não entra.

Não escreva: narração do código, histórico da mudança ("changed after review"),
código comentado, justificativa de gambiarra (conserte a causa raiz ou abra issue)
nem supressão de lint/tipo (`@SuppressWarnings`, `# noqa`, `# type: ignore`,
`//nolint`, `@ts-ignore`, `eslint-disable`) sem `#<issue>` ou `ADR-NNNN` na mesma linha.

Se a restrição que você quer comentar pode virar tipo, validação, teste ou regra
de lint, codifique-a em vez de comentar. Ao mudar código comentado, atualize ou
apague o comentário: comentário errado é pior que nenhum.

Esta regra é verificada no CI (`scripts/check-comments`); não dependa só deste texto.
Decisão no ADR-0004, com o formato do ponteiro no ADR-0010.

## Testes

Teste afirma sobre a saída e o efeito visível pela entrada pública, nunca sobre as
chamadas que o código faz. Camadas C1–C4 do CI no ADR-0002.

### Categoria

Vem do recurso que o teste usa, não do tamanho (ADR-0015), com o mesmo nome nas quatro
linguagens e marcada pelo mecanismo nativo de cada uma. O CI escolhe a camada por ela;
não filtre por nome de teste.

- `unit`: em processo, sem Docker nem rede. A borda HTTP em processo é `unit`.
- `integration`: precisa de Docker. Testcontainers só se importa aqui.
- `architecture`: regra estrutural, não comportamento.
- `acceptance`: marca somada a `unit` ou `integration`.

### Seams obrigatórias

- Script em `scripts/`: testado pela CLI contra um repositório git de fixture.
- Serviço: **Teste Unitário** do `domain`, teste de borda e, para cada porta, a suíte de
  contrato rodando contra a Fake (`unit`) e contra o adapter real (`integration`).
- `web/`: teste de componente com Testing Library, consultando por papel e nome acessível.
- Contrato entre serviços: schema em `contracts/<nome>/`, no `dependsOn` dos dois lados, e
  **Teste Unitário** do produtor e do consumidor validando contra ele. Sem Pact.

### Cobertura do Diff

Pelo menos 90% das linhas executáveis de produção que o PR muda num **Serviço Afetado**,
somando todas as categorias, medida na C2 pelo `scripts/diff-coverage` (ADR-0013). Sem
marcador de exclusão; exclusão por caminho só de código gerado.

### Só Fake

Biblioteca de mock é banida pelo linter (ADR-0012). Toda porta tem uma `Fake<Port>` em
memória no suporte de teste do serviço, consultada pelo estado e não pelas chamadas, e a
suíte de contrato da porta a mantém fiel ao adapter real.

### Determinismo

- O `domain` recebe tempo pela porta `Clock` e aleatoriedade por porta de gerador.
- Sem sleep em teste: espere por polling com prazo.
- A seed vem de `REN_FOOTBALL_TEST_SEED`; sem ela, o helper sorteia uma e a imprime.

### Testcontainers

A imagem vem do `compose.yaml` da raiz, com digest. Precisa de outra? Acrescente ao
Compose. Um container por suíte, sem `reuse`.

### Teste de Aceitação

Gherkin em inglês, com os steps, em `acceptance/` do serviço, pela borda pública (ADR-0014).

1. Entra antes, num PR `test(acceptance): ...` que só toca `acceptance/`. Cenário novo
   nasce com `@pending @issue-<n>`: é um **Cenário Pendente**, e o runner o exclui.
2. O PR de implementação só apaga o `@pending`. Cenário ou step errado não se edita:
   abra issue contra a aceitação.

O `scripts/acceptance-guard` cobra as duas regras.

## Fluxo de trabalho

Um ciclo por domínio, um domínio por sessão:

```
/grill-with-docs → /to-spec → /to-tickets → /implement
```

- O grilling interroga o domínio contra o `requisitos.md`, o glossário e os ADRs. É ali que as decisões nascem; as que merecem registro viram ADR (ADR-0001). Grilling e ADR fazem commit no repositório de documentação.
- A spec é uma issue deste repositório com label `spec`: itens `**US1.**`, `**D1.**`, `**T1.**`, e cada `D` nomeia a checagem que a faz valer. Emenda é comentário, feita por `scripts/spec-amend`, nunca edição do corpo. Ela fecha sozinha quando o último ticket fecha (`scripts/spec-close`). As specs de `.scratch/` são acervo.
- Os tickets são sub-issues da spec, em fatias verticais; cada critério de aceite cita os itens que entrega, e o `scripts/ticket-coverage` recusa o corte se sobrar item. A sessão que implementa começa por `scripts/claim`, que atribui o ticket e imprime a spec. Cada ticket leva a milestone do domínio (`M0`–`M3`) lida do `domains:` do `requisitos.md`.

Um ADR que acompanha uma mudança de código entra no repositório de documentação antes do PR de código.

As skills desse fluxo ficam em `.claude/skills/`, e o plugin pstack que o `/implement` usa vem do `.claude/settings.json`, com os modelos em `.claude/rules/pstack-models.md`. Qualquer sessão deste repositório as carrega, filhas do `/sloth` inclusive.

## Branches

- `develop` é integração e branch padrão. Branch de trabalho nasce dela e volta por PR pela merge queue, com **rebase** de um único commit: antes do PR, a branch vira um commit só em cima da `develop`, com autor e committer `Gabriel Machado <gmomenezes@gmail.com>`, para o autor sobreviver ao merge (o squash grava o autor do PR). Nada entra por push direto, documentação inclusive.
- `main` é release: atualizada só por PR de release, com merge commit, seguido de tag `v0.N.0`.
- A mensagem desse commit único é o título do PR: inglês, Conventional Commits.

## Arquitetura (alvo)

Microsserviços em Java/Spring Boot, Python/FastAPI, Go e TypeScript/Next.js, com Clean Architecture dentro de cada serviço: `domain` não importa framework, banco, HTTP nem mensageria. Banco por serviço. Detalhes e decisões entram por ADR à medida que cada domínio é grilhado.

## Segurança

Toda resposta de LLM é dado não confiável: validada antes de usar, nunca executada (restrição C04 do `requisitos.md`). Chave de API só em variável de ambiente ou cofre, nunca no código nem no front-end.

## Licença

PolyForm Noncommercial 1.0.0 ([`LICENSE.md`](LICENSE.md)). Arquivo de código novo leva `SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0` no cabeçalho.
