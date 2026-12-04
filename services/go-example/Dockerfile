# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM golang:1.27.4-alpine3.24@sha256:70bd7ddea8b6cbe5d6943cde279d6b67feb10cc924fb9100d1d8757c1575b280 AS build
ENV CGO_ENABLED=0 GOTOOLCHAIN=local
WORKDIR /src
COPY services/go-example/go.mod services/go-example/go.sum ./
RUN --mount=type=cache,target=/go/pkg/mod go mod download
COPY services/go-example/ ./
RUN --mount=type=cache,target=/go/pkg/mod --mount=type=cache,target=/root/.cache/go-build \
    go build -trimpath -ldflags="-s -w" -o /out/go-example ./cmd/go-example

FROM alpine:3.24.4@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf
COPY --from=build /out/go-example /usr/local/bin/go-example
USER nobody
EXPOSE 8080
ENTRYPOINT ["/usr/local/bin/go-example"]
