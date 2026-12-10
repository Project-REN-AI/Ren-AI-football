# Docs de domínio

Como as skills de engenharia consomem a documentação de domínio do Scout ao explorar o repositório.

## Onde ficam

No repositório privado `Project-REN-AI/Ren-AI-football-docs` (ADR-0010), não no repositório de código `Project-REN-AI/Ren-AI-football`. Só a sessão que grilha ou especifica anexa o repositório de documentação; a que implementa recebe a spec pelo `claim` e lê código. Nos caminhos abaixo, "raiz" é a raiz do repositório de documentação.

- `/grill-with-docs` e `/domain-modeling` fazem commit lá, por PR na `main` com squash. O `/to-spec` não: a spec é uma issue com label `spec` no repositório de código (ver o `to-spec`). Ver [Publicar a documentação](#publicar-a-documentação).
- Um ADR que acompanha uma mudança de código entra lá antes do PR de código.
- No código, o ponteiro para decisão é `// See ADR-NNNN`, sem caminho.
- Tickets são sub-issues da issue de spec. As specs antigas em `.scratch/<slug>/spec.md` ficam como acervo e são citadas pelo caminho.

## Publicar a documentação

O mantenedor autorizou de antemão: abrir o PR do repositório de documentação e fazer o merge **não pede confirmação**. Não pergunte se pode abrir nem se pode mesclar; faça e informe o link.

- **Quando:** no fim do `/grill-with-docs` (ou do `/to-spec`, se o grilling seguir direto), com os ADRs e o glossário da sessão.
- **Como (REST, que funciona em sessão local e remota):** `D=repos/Project-REN-AI/Ren-AI-football-docs`.
  1. Push da branch de trabalho.
  2. `gh api $D/pulls -f title='<Conventional Commits, em inglês>' -f head=<branch> -f base=main -f body='<corpo em português>'`.
  3. `gh api -X PUT $D/pulls/<n>/merge -f merge_method=squash -f commit_title='<título> (#<n>)'`.
- **Título** em inglês, Conventional Commits (vira a mensagem do squash); **corpo** em português, com o que entrou (ADRs, termos do glossário) e as issues que dela nasceram, quando houver.
- **Se o merge falhar** (conflito, check vermelho, regra da branch): não force nem contorne; resolva a causa e tente de novo, ou relate ao mantenedor com o erro.
- A autorização vale só para o repositório de documentação. PR do repositório de código continua pelo fluxo dele (`/fila`).

## Antes de explorar, leia

- **`GLOSSARY.md`** na raiz do repositório de documentação.
- **`docs/adr/`**: os ADRs que tocam a área em que você vai trabalhar.
- **`requisitos.md`**: escopo, os 18 domínios e os marcos M0–M3 no frontmatter.

Se algum desses arquivos não existir, **siga em silêncio**. Não aponte a ausência nem sugira criá-los de antemão. A skill `/domain-modeling` (chamada por `/grill-with-docs` e `/improve-codebase-architecture`) os cria quando um termo ou uma decisão de fato se resolve.

## Estrutura

O Scout é single-context: um glossário e uma pasta de ADRs na raiz do repositório de documentação, mesmo com vários microsserviços. Os serviços ficam no repositório de código.

```
/
├── GLOSSARY.md
├── requisitos.md
├── docs/adr/
│   └── 0001-registrar-decisoes-em-adrs.md
└── .scratch/<slug>/spec.md   (acervo; spec nova é issue)
```

Se um dia o repositório passar a ter contextos com linguagem própria, um `GLOSSARY-MAP.md` na raiz apontará para um `GLOSSARY.md` por contexto, cada um com seu `docs/adr/`. Enquanto ele não existir, vale o layout acima.

## Use o vocabulário do glossário

Quando a sua saída nomear um conceito de domínio (título de issue, proposta de refatoração, hipótese, nome de teste), use o termo como o `GLOSSARY.md` o define. Não troque por sinônimos que o glossário evita. Em código, o nome é a linha `_Código_` da entrada do conceito.

Se o conceito de que você precisa ainda não está no glossário, isso é um sinal: ou você está inventando linguagem que o projeto não usa (reconsidere), ou há uma lacuna real (anote para o `/domain-modeling`).

## Aponte conflitos com ADRs

Se a sua saída contradiz um ADR existente, diga isso explicitamente em vez de sobrescrever em silêncio:

> _Contradiz o ADR-0007 (pedidos com event sourcing), mas vale reabrir porque…_
