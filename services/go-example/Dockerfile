# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM golang:1.27.5-alpine3.24@sha256:73ccbb50bd7aee45389a12248d61e76f144a841429551fd6208201b535b09868 AS build
ENV CGO_ENABLED=0 GOTOOLCHAIN=local
WORKDIR /src
COPY services/go-example/go.mod services/go-example/go.sum ./
RUN --mount=type=cache,target=/go/pkg/mod go mod download
COPY services/go-example/ ./
RUN --mount=type=cache,target=/go/pkg/mod --mount=type=cache,target=/root/.cache/go-build \
    go build -trimpath -ldflags="-s -w" -o /out/go-example ./cmd/go-example

FROM alpine:3.25.1@sha256:deacde40308b959536d03736c06b3d40e090189155a25fe244ec5c606cf9dc2e
COPY --from=build /out/go-example /usr/local/bin/go-example
USER nobody
EXPOSE 8080
ENTRYPOINT ["/usr/local/bin/go-example"]
