// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ApiFailure } from "../../http/api-request";
import { problemMessage } from "../../domain/problem-message";
import { Alert } from "./alert";
import { CopyButton } from "./copy-button";

/**
 * Why a call to a service failed, in Portuguese by the ProblemCode alone; the trace id, when there is one, waits
 * in the details for the support.
 */
export function FailureAlert({ failure }: { readonly failure: ApiFailure }) {
  return (
    <Alert status="error" title={problemMessage(failure)}>
      {failure.traceId === undefined ? null : (
        <details className="grid gap-2">
          <summary className="cursor-pointer">Detalhes para o suporte</summary>
          <p className="flex flex-wrap items-center gap-2">
            <code className="font-mono text-xs">{failure.traceId}</code>
            <CopyButton text={failure.traceId} label="Copiar identificador" />
          </p>
        </details>
      )}
    </Alert>
  );
}
