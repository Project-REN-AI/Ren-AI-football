// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"encoding/base64"
	"net/http"
	"slices"
	"strings"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
)

const (
	webSocketVersion  = "13"
	webSocketKeyBytes = 16
)

func (h replayRoutes) watch(w http.ResponseWriter, r *http.Request) {
	sent := query{values: r.URL.Query()}
	id := sent.replayID(r)
	after := sent.optional(afterParameter, 0, 0, maxIndex)
	sent.fieldErrors = append(sent.fieldErrors, handshakeErrors(r)...)

	if len(sent.fieldErrors) > 0 {
		h.problems.WriteInvalidRequest(w, r, sent.fieldErrors...)

		return
	}

	if _, err := h.replays.Get(r.Context(), id); err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	h.stream(w, r, id, after)
}

func handshakeErrors(r *http.Request) []problem.FieldError {
	var refused []problem.FieldError

	require := func(name string, valid bool, detail string) {
		if !valid {
			refused = append(refused, problem.ParameterError(name, detail))
		}
	}

	require("Origin", len(r.Header.Values("Origin")) > 0, "is required")
	require("Upgrade", r.Method == http.MethodGet && r.ProtoAtLeast(1, 1) && hasToken(r.Header, "Upgrade", "websocket"), "must be websocket")
	require("Connection", hasToken(r.Header, "Connection", "Upgrade"), "must be Upgrade")
	require("Sec-WebSocket-Version", r.Header.Get("Sec-WebSocket-Version") == webSocketVersion, "must be "+webSocketVersion)

	keys := r.Header.Values("Sec-WebSocket-Key")
	require("Sec-WebSocket-Key", len(keys) == 1 && isWebSocketKey(keys[0]), "must be one value of 16 bytes in base64")

	return refused
}

func hasToken(header http.Header, name, token string) bool {
	return slices.ContainsFunc(header.Values(name), func(value string) bool {
		return slices.ContainsFunc(strings.Split(value, ","), func(sent string) bool {
			return strings.EqualFold(strings.TrimSpace(sent), token)
		})
	})
}

func isWebSocketKey(value string) bool {
	key, err := base64.StdEncoding.DecodeString(strings.TrimSpace(value))

	return err == nil && len(key) == webSocketKeyBytes
}
