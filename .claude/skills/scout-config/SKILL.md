---
name: scout-config
description: "Issue tracker, triage labels and domain-doc layout of the Ren AI Football (Scout) repo. Load it before any work that reads or writes issues, labels, PRs, GLOSSARY.md, ADRs or specs of the product (the docs live in the private Project-REN-AI/Ren-AI-football-docs): to-spec, to-tickets, triage, implement, fila, grill-with-docs, wayfinder. It is the per-repo configuration that setup-matt-pocock-skills would otherwise write into the project."
---

# Configuração do Scout para as skills

Configuração por repositório que as skills de engenharia assumem, para o [Ren AI Football (Scout)](https://github.com/Project-REN-AI/Ren-AI-football). Fica aqui, e não no repositório do produto, para que nada de agente entre no repositório público.

Quando uma skill disser que o issue tracker, as labels de triagem ou os docs de domínio "deveriam ter sido fornecidos", são estes:

## Issue tracker

GitHub Issues de `Project-REN-AI/Ren-AI-football`. Ver [issue-tracker.md](issue-tracker.md).

## Labels de triagem

As cinco labels padrão, cada uma com o nome do papel canônico (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`), já criadas no repositório. Ver [triage-labels.md](triage-labels.md).

## Docs de domínio

Single-context: `requisitos.md`, `GLOSSARY.md` e `docs/adr/` na raiz do repositório de documentação `Project-REN-AI/Ren-AI-football-docs` (ADR-0010), lido só pelo grilling e pelo `to-spec`. Spec nova é issue com label `spec` no repositório de código; as de `.scratch/<slug>/spec.md` ficam como acervo. Ver [domain.md](domain.md).
