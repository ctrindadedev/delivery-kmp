# syntax=docker/dockerfile:1

FROM golang:1.26 AS build
WORKDIR /src

COPY go.mod go.sum ./
RUN --mount=type=cache,target=/go/pkg/mod go mod download

COPY . .
RUN --mount=type=cache,target=/go/pkg/mod \
    --mount=type=cache,target=/root/.cache/go-build \
    CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/catalogo ./cmd/server

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/catalogo /catalogo
USER nonroot:nonroot

ENV CATALOGO_PORTA=50051
EXPOSE 50051
HEALTHCHECK --interval=10s --timeout=3s --start-period=5s --retries=3 CMD ["/catalogo", "-healthcheck"]
ENTRYPOINT ["/catalogo"]
