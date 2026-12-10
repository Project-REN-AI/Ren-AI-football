# Issue tracker: GitHub

Issues e specs do Scout ficam no GitHub Issues de `Project-REN-AI/Ren-AI-football`. Use o CLI `gh`.

A spec é uma issue com label `spec`, sem triagem e sem assignee; os tickets são sub-issues dela. Os scripts do repositório de código fazem as operações que têm trava: `scripts/claim` (reivindicar), `scripts/spec-amend` (emendar a spec) e `scripts/ticket-coverage` (conferir o corte). Ela fecha quando o último ticket fecha.

Nunca abra issue em outro repositório: nem no de skills (`Project-REN-AI/skills`), nem em `mattpocock/skills`. Antes do primeiro `gh issue create` da sessão, confira o alvo com `gh api repos/Project-REN-AI/Ren-AI-football --jq .full_name`.

## Sessão local ou remota

- **Sessão local:** os comandos `gh issue …` e `gh pr …` abaixo funcionam como estão.
- **Sessão remota (claude.ai/code):** o GraphQL do GitHub é bloqueado, então `gh issue`, `gh pr` e `gh label` falham com HTTP 403. Use as ferramentas do GitHub MCP (`mcp__github__*`) ou `gh api` na API REST, como nos equivalentes marcados com **REST** abaixo. Auto-merge, threads de review e draft/ready-for-review usam as rotas `…/pulls/<n>/ccr/…` que a própria mensagem de erro do 403 lista.

## Convenções

Nos comandos REST, `R=repos/Project-REN-AI/Ren-AI-football`.

- **Criar uma issue**: `gh issue create --title "..." --body "..."`, com heredoc para corpo de várias linhas. **REST:** `gh api $R/issues -f title='...' -f body='...' -f 'labels[]=ready-for-agent' -F milestone=<número>`.
- **Ler uma issue**: `gh issue view <n> --json number,title,body,labels,comments`. **REST:** `gh api $R/issues/<n>` e `gh api $R/issues/<n>/comments`.
- **Listar issues**: `gh issue list --state open --json number,title,body,labels,comments --jq '[.[] | {number, title, body, labels: [.labels[].name], comments: [.comments[].body]}]'`, com filtros `--label` e `--state`. **REST:** `gh api "$R/issues?state=open&labels=<label>" --jq '.[] | select(.pull_request | not) | {number, title, labels: [.labels[].name]}'`.
- **Tornar uma issue sub-issue de outra**: `gh issue create --parent <pai> ...`, ou `gh issue edit <pai> --add-sub-issue <filha>` depois (`gh` 2.94+). **REST:** `gh api --method POST $R/issues/<pai>/sub_issues -F sub_issue_id=<id-da-filha>`, com o **database id** (ver **Bloqueio**). Sem sub-issues, ponha `Part of #<pai>` no topo do corpo da filha.
- **Bloqueio**: as **dependências nativas de issue** do GitHub, a representação canônica e visível na interface. Crie a aresta com `gh issue create --blocked-by <n>,<n> ...` ou `gh issue edit <filha> --add-blocked-by <bloqueadora>` (`gh` 2.94+). **REST:** `gh api --method POST $R/issues/<filha>/dependencies/blocked_by -F issue_id=<id-da-bloqueadora>`, onde o id é o **database id** numérico (`gh api $R/issues/<n> --jq .id`), _não_ o `#número` nem o `node_id`. Onde dependências não estiverem disponíveis, use uma linha `Blocked by: #<n>, #<n>` no topo do corpo da filha. Um ticket está desbloqueado quando todas as bloqueadoras estão fechadas.
- **Contar bloqueadoras abertas**: `gh api $R/issues/<n> --jq .issue_dependencies_summary.blocked_by` (só as abertas; 0 quer dizer que dá para começar).
- **Comentar**: `gh issue comment <n> --body "..."`. **REST:** `gh api $R/issues/<n>/comments -f body='...'`.
- **Aplicar / remover labels**: `gh issue edit <n> --add-label "..."` / `--remove-label "..."`. **REST:** `gh api $R/issues/<n>/labels -f 'labels[]=...'` / `gh api --method DELETE $R/issues/<n>/labels/<label>`.
- **Fechar**: publique a explicação com um comentário, depois `gh issue close <n>`. Numa issue já fechada, `gh issue close --comment` descarta o comentário e ainda sai com 0. **REST:** `gh api --method PATCH $R/issues/<n> -f state=closed -f state_reason=completed` (ou `not_planned`).

Milestones (`M0`–`M3`) seguem a seção **Milestone** do `to-tickets`. **REST** para achar ou criar: `gh api $R/milestones --jq '.[] | {number, title}'` e `gh api $R/milestones -f title=M0`.

## PRs como superfície de triagem

**PRs como superfície de pedidos: não.** _(Troque para `sim` se o repositório passar a tratar PRs externos como pedidos de funcionalidade; o `/triage` lê esta marcação.)_

Com `sim`, os PRs passam pelas mesmas labels e estados das issues, com os equivalentes `gh pr`:

- **Ler um PR**: `gh pr view <n>`, depois `gh pr view <n> --comments` e `gh pr diff <n>` para o diff.
- **Listar PRs externos para triagem**: `gh api --paginate "$R/pulls?state=open" --jq '.[] | select(.author_association | IN("OWNER","MEMBER","COLLABORATOR") | not) | {number, title, author: .user.login, author_association, labels: [.labels[].name]}'`.
- **Comentar / rotular / fechar**: `gh pr comment`, `gh pr edit --add-label`/`--remove-label`, `gh pr close`.

O GitHub usa uma só sequência de números para issues e PRs, então um `#42` solto pode ser qualquer um: resolva com `gh pr view 42` e, se falhar, `gh issue view 42`.

## Quando uma skill disser "publique no issue tracker"

Crie uma issue no GitHub, em português (corpo e título; o código citado continua em inglês).

## Quando uma skill disser "busque o ticket"

Leia como em **Ler uma issue** acima.

## Operações de wayfinding

Usadas pelo `/wayfinder`. O **mapa** é uma issue única com issues **filhas** como tickets.

- **Mapa**: uma issue com a label `wayfinder:map`, com o corpo Notes / Decisions-so-far / Fog. `gh issue create --label wayfinder:map`.
- **Ticket filho**: uma issue ligada ao mapa como sub-issue (ver **Tornar uma issue sub-issue de outra**). Sem sub-issues, ponha a filha numa task list no corpo do mapa e `Part of #<mapa>` no topo do corpo da filha. Labels: `wayfinder:<tipo>` (`research`/`prototype`/`grilling`/`task`). Ao ser reivindicado, o ticket é atribuído a quem conduz.
- **Bloqueio**: ver **Bloqueio** em Convenções.
- **Fronteira**: liste as filhas abertas do mapa, descarte as que têm bloqueadora aberta ou responsável atribuído; a primeira na ordem do mapa vence.
- **Reivindicar**: `gh issue edit <n> --add-assignee @me`, a primeira escrita da sessão.
- **Resolver**: comente a resposta, feche a issue e acrescente um ponteiro de contexto (resumo + link) ao Decisions-so-far do mapa.
