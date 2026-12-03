# `common.invalid-request`

**Status:** `400` · **Title:** Invalid Request

## Quando ocorre

A requisição está malformada (corpo que não é JSON válido, por exemplo) ou tem campo inválido: ausente, com tipo errado ou fora do formato. Quando a falha é de campo, o corpo traz a lista `errors`, com um item por campo inválido. Cada item tem um `detail` e exatamente um localizador:

- `pointer`: JSON Pointer para o membro inválido do corpo da requisição (`/match/kickoff`);
- `parameter`: nome do parâmetro inválido de query, path ou cabeçalho (`name`).

## O que o cliente deve fazer

Corrigir a requisição antes de repetir: repetir igual dá o mesmo erro. Use `errors` para apontar todos os campos de uma vez.
