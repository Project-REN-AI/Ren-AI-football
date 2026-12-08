# Ren AI Football (Scout)

Plataforma de inteligência para futebol, projeto de estudo e portfólio. O codinome do produto é **Scout**. O que ele faz está no [`README.md`](README.md).

A documentação que decide não fica aqui: `requisitos.md` (escopo, os 17 domínios e os marcos M0–M3 no frontmatter), `GLOSSARY.md` (linguagem do domínio), `docs/adr/` (decisões) e `.scratch/<slug>/spec.md` (specs) moram no repositório privado `Project-REN-AI/Ren-AI-football-docs`, carregado junto nas sessões (ADR-0010). Os caminhos citados abaixo são desse repositório. O código nasce dela.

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

Um bom teste exercita a entrada pública e afirma sobre a saída e o efeito visível,
nunca sobre funções internas nem sobre as chamadas que o código faz.

**Categoria pelo recurso que o teste usa, não pelo tamanho** (ADR-0015), com o mesmo
nome nas quatro linguagens:

- `unit`: em processo, sem Docker nem rede. A borda HTTP em processo também é `unit`.
- `integration`: precisa de Docker (Testcontainers). Só aqui se importa Testcontainers.
- `architecture`: regra estrutural do código, não comportamento.
- `acceptance`: marca somada a `unit` ou `integration` (ver abaixo).

A marcação é a nativa de cada linguagem: tag JUnit no Java (sem tag é `unit`),
`*_integration_test.go` com build tag `integration` no Go, diretório marcado pelo
`conftest` no Python, projeto do Vitest por sufixo de arquivo (`*.integration.test.ts`)
no TypeScript. O CI escolhe a camada por ela; não filtre por nome de teste.

**Seams obrigatórias por tipo de módulo:**

- Script em `scripts/`: a CLI sobre um repositório git de fixture.
- Serviço: um **Teste Unitário** do `domain`, um teste de borda e uma suíte de contrato
  por porta, rodando contra a Fake (`unit`) e contra o adapter real (`integration`).
- `web/`: teste de componente com Testing Library no Vitest (`*.test.tsx`, `happy-dom`),
  consultando por papel e nome acessível; `data-testid` só quando não há papel.
- Contrato entre serviços: schema em `contracts/<nome>/`, declarado no `dependsOn` do
  `service.json` dos dois lados, e **Teste Unitário** do produtor e do consumidor
  validando contra ele a mensagem que produz e a que aceita. Pact não entra.

**Cobertura do Diff de 90%** (ADR-0013): das linhas executáveis de produção que o PR
adiciona ou altera num **Serviço Afetado**, pelo menos 90% executadas por algum teste,
somando todas as categorias. Medida na C2 pelo `scripts/diff-coverage` e bloqueia o
`gate`. Não existe marcador de exclusão (`pragma: no cover` e afins): a folga de 10% é
para a linha que não dá para cobrir. Exclusão por caminho, só de código gerado.

**Só Fake, nunca mock** (ADR-0012). Mockito, `unittest.mock`, `pytest-mock`, gomock,
`testify/mock`, `vi.mock`, `vi.fn` e `vi.spyOn` são banidos pelo linter. Toda porta tem
uma `Fake<Porta>` em memória no suporte de teste do serviço, com estado consultado por
métodos próprios, e uma suíte de contrato da porta escrita uma vez e rodada contra a
Fake e contra o adapter real. Testar "publicou o evento" é afirmar que a Fake tem o
evento. Espiar efeito de plataforma (stdout) é a única exceção, com a supressão na
mesma linha e `See ADR-0012`.

**Determinismo:**

- O `domain` não usa o relógio nem a aleatoriedade da plataforma: tempo entra pela porta
  `Clock`, aleatoriedade por porta de gerador, cada uma com sua Fake.
- Sleep é banido em teste (`Thread.sleep`, `time.sleep`, `time.Sleep`, `setTimeout`).
  Espere por polling com prazo: Awaitility, helper de suporte no Python,
  `assert.Eventually`, `vi.waitFor`.
- A seed vem de `SCOUT_TEST_SEED`; sem ela, o helper de suporte sorteia uma e a imprime.

**Testcontainers pelo Compose:** a imagem vem do `compose.yaml` da raiz, lida pelo helper
de suporte de cada linguagem, com digest `@sha256:`. Precisa de outra imagem? Acrescente
ao Compose. Um container por suíte, sem `reuse`.

**Teste de Aceitação** (ADR-0014): Gherkin em inglês, com os steps, em `acceptance/` na
raiz do serviço, exercitando só a borda pública (importa só o ponto de subida, as Fakes
e `contracts/`).

1. Entra antes da implementação, num PR próprio de título `test(acceptance): ...` que só
   toca `acceptance/`. Todo cenário novo nasce com `@pending @issue-<n>`, citando o
   ticket que vai fazê-lo passar: é um **Cenário Pendente**, e o runner o exclui.
2. No PR de implementação, a única mudança permitida em `acceptance/` é apagar o
   `@pending`. Cenário ou step errado não se edita: abra issue contra a aceitação.

O `scripts/acceptance-guard` cobra as duas regras na C1, e a C4 abre issue quando o
ticket de um **Cenário Pendente** já fechou.

## Fluxo de trabalho

Um ciclo por domínio, um domínio por sessão:

```
/grill-with-docs → /to-spec → /to-tickets → /implement
```

- O grilling interroga o domínio contra o `requisitos.md`, o glossário e os ADRs. É ali que as decisões nascem; as que merecem registro viram ADR (ADR-0001). Grilling, spec e ADR fazem commit no repositório de documentação.
- A spec vai para `.scratch/<slug>/spec.md` no repositório de documentação. Specs anteriores entram como pressuposto, citadas pelo caminho. Issue e PR daqui citam a spec como `Project-REN-AI/Ren-AI-football-docs:.scratch/<slug>/spec.md`.
- Os tickets são GitHub Issues deste repositório, em fatias verticais, com a milestone do domínio (`M0`–`M3`) lida do `domains:` do `requisitos.md`.

Um ADR que acompanha uma mudança de código entra no repositório de documentação antes do PR de código.

As skills desse fluxo não ficam neste repositório: vêm do repositório privado de skills do autor, carregado junto nas sessões.

## Branches

- `develop` é integração e branch padrão. Branch de trabalho nasce dela e volta por PR com **squash**, pela merge queue. Nada entra por push direto, documentação inclusive.
- `main` é release: atualizada só por PR de release, com merge commit, seguido de tag `v0.N.0`.
- O título do PR vira a mensagem do commit na `develop`: inglês, Conventional Commits.

## Arquitetura (alvo)

Microsserviços em Java/Spring Boot, Python/FastAPI, Go e TypeScript/Next.js, com Clean Architecture dentro de cada serviço: `domain` não importa framework, banco, HTTP nem mensageria. Banco por serviço. Detalhes e decisões entram por ADR à medida que cada domínio é grilhado.

## Segurança

Toda resposta de LLM é dado não confiável: validada antes de usar, nunca executada (restrição C04 do `requisitos.md`). Chave de API só em variável de ambiente ou cofre, nunca no código nem no front-end.

## Licença

PolyForm Noncommercial 1.0.0 ([`LICENSE.md`](LICENSE.md)). Arquivo de código novo leva `SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0` no cabeçalho.
