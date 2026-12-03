# `example.blank-name`

**Status:** `422` · **Title:** Blank Name

## Quando ocorre

Só nos serviços-exemplo: `GET /greetings?name=` recebeu um `name` presente, mas em branco (vazio ou só com espaços). A requisição está bem-formada, mas viola a regra do domínio de que todo cumprimento tem um nome. Sem o parâmetro `name`, o erro é outro: [`common.invalid-request`](common.invalid-request.md).

## O que o cliente deve fazer

Mandar um `name` com pelo menos um caractere que não seja espaço.
