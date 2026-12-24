// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Problem, ProblemCode } from "./problem";

export const GENERIC_PROBLEM_MESSAGE = "Não foi possível concluir a ação. Tente novamente.";

const MESSAGES = new Map(
  Object.entries({
    "common.internal-error": "Algo deu errado do nosso lado. Tente novamente em instantes.",
    "common.invalid-request": "Alguns dados enviados não são válidos. Confira e tente novamente.",
    "common.not-found": "Não encontramos o que você procurou.",
    "common.method-not-allowed": "Essa ação não está disponível aqui.",
    "common.rate-limited": "Muitas tentativas seguidas. Aguarde um pouco e tente de novo.",
    "common.dependency-unavailable": "Um serviço de que dependemos está fora do ar. Tente novamente em instantes.",
    "example.blank-name": "Preencha o nome.",
    "catalog.competition-not-found": "Não encontramos essa Competição.",
    "catalog.season-not-found": "Não encontramos essa Temporada.",
    "catalog.team-not-found": "Não encontramos esse Time.",
    "catalog.player-not-found": "Não encontramos esse Jogador.",
    "catalog.match-not-found": "Não encontramos essa Partida.",
    "catalog.match-link-not-found": "Essa Partida ainda não tem Ligação de Partida.",
    "catalog.sync-not-found": "Não encontramos essa Sincronização do Catálogo.",
    "catalog.sync-in-progress": "Já há uma Sincronização do Catálogo rodando. Acompanhe o desfecho dela.",
    "catalog.unknown-competition": "Essa Competição não está entre as sincronizadas.",
    "catalog.unknown-data-provider": "Essa Fonte de Dados não é conhecida; nada foi expurgado.",
    "ingestion.batch-not-found": "Não encontramos esse Lote de Ingestão.",
    "ingestion.batch-not-reopenable": "Só reabrimos um Lote de Ingestão que falhou ou foi rejeitado.",
    "ingestion.raw-record-not-found": "Não encontramos esse Dado Bruto nem essa versão dele.",
    "ingestion.unknown-edition": "Essa edição do StatsBomb não está entre as ingeridas; nenhum lote foi planejado.",
    "live.match-not-replayable": "Não dá para reproduzir essa Partida.",
    "live.replay-not-found": "Não encontramos esse Replay. Ele pode ter expirado.",
    "live.replay-not-active": "Esse Replay já terminou. Crie outro para assistir de novo.",
    "live.too-many-replays": "Já há Replays demais em andamento. Encerre um deles e tente de novo.",
    "live.reprocessing-in-progress": "Já há um reprocessamento da DLQ rodando. Espere ele terminar.",
  }) as [ProblemCode, string][],
) as ReadonlyMap<ProblemCode, string>;

/**
 * Portuguese text for the screen, chosen only by the ProblemCode of `problem`; never its title or detail.
 * Falls back to GENERIC_PROBLEM_MESSAGE for a code without a message.
 */
export function problemMessage(problem: Pick<Problem, "code">): string {
  return MESSAGES.get(problem.code) ?? GENERIC_PROBLEM_MESSAGE;
}
