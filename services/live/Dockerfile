# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM golang:1.27.5-alpine3.24@sha256:73ccbb50bd7aee45389a12248d61e76f144a841429551fd6208201b535b09868 AS build
ENV CGO_ENABLED=0 GOTOOLCHAIN=local
WORKDIR /src
COPY services/live/go.mod services/live/go.sum ./
RUN --mount=type=cache,target=/go/pkg/mod go mod download
COPY services/live/ ./
RUN --mount=type=cache,target=/go/pkg/mod --mount=type=cache,target=/root/.cache/go-build \
    go build -trimpath -ldflags="-s -w" -o /out/live ./cmd/live

FROM alpine:3.25.1@sha256:deacde40308b959536d03736c06b3d40e090189155a25fe244ec5c606cf9dc2e
COPY --from=build /out/live /usr/local/bin/live
COPY contracts/catalog/openapi.yaml /contracts/catalog/
COPY contracts/ingestion/openapi.yaml /contracts/ingestion/
COPY contracts/live/match-event.schema.json /contracts/live/
COPY contracts/problem/schema.json /contracts/problem/
ENV CONTRACTS_DIR=/contracts
USER nobody
EXPOSE 8080 8081
ENTRYPOINT ["/usr/local/bin/live"]
