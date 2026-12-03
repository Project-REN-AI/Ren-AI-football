# `common.dependency-unavailable`

**Status:** `503` · **Title:** Dependency Unavailable

## Quando ocorre

Uma dependência de que o serviço precisa para responder (banco, fila, outro serviço, API externa) está fora do ar ou com o circuito aberto. A requisição estava correta.

## O que o cliente deve fazer

Tentar de novo mais tarde, com espera crescente entre as tentativas; se a resposta trouxer `Retry-After`, respeitá-lo. Não corrigir a requisição: o problema não está nela.
