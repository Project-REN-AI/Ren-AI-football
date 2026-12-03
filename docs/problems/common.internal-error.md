# `common.internal-error`

**Status:** `500` · **Title:** Internal Error

## Quando ocorre

O serviço encontrou um erro que não tem mapeamento para nenhum outro Código de Problema: uma falha inesperada no próprio serviço, não na requisição. O `detail` nunca traz a causa (mensagem de exceção, stack, SQL ou nome de classe); ela fica no log do serviço, correlacionada pelo `traceId`.

## O que o cliente deve fazer

Não corrigir a requisição: o problema não está nela. Uma nova tentativa pode funcionar se a falha for passageira; se persistir, reporte o `traceId` da resposta a quem mantém o serviço.
