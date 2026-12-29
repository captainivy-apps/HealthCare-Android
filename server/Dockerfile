# syntax=docker/dockerfile:1

# Base images come from the Tencent Cloud domestic mirror by default.
# On machines where that mirror is unreachable (e.g. outside Tencent Cloud),
# set DOCKER_IMAGE_REGISTRY=docker.io/library in server/.env (docker-compose
# passes it as the IMAGE_REGISTRY build arg), or build directly with:
#   docker build --build-arg IMAGE_REGISTRY=docker.io/library -t healthcare-server .
ARG IMAGE_REGISTRY=mirror.ccs.tencentyun.com/library

# ---- build stage ----
FROM ${IMAGE_REGISTRY}/golang:1.23-bookworm AS build
WORKDIR /src
COPY . .
# Go modules are vendored under ./vendor, so no network/proxy is needed here.
RUN CGO_ENABLED=0 GOOS=linux go build -mod=vendor -trimpath -ldflags="-s -w" -o /out/healthcare-server ./cmd/server

# ---- runtime stage: Go API server only (MySQL runs in its own container) ----
FROM ${IMAGE_REGISTRY}/debian:bookworm-slim AS runtime
ENV TZ=Asia/Shanghai
# The slim image has no CA bundle yet. Copy it from the build stage first so the
# Tencent mirror can be reached over HTTPS (it redirects HTTP -> HTTPS).
COPY --from=build /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-certificates.crt
# Debian apt sources -> Tencent Cloud domestic mirror (https)
RUN set -eux; \
    if [ -f /etc/apt/sources.list.d/debian.sources ]; then \
      sed -i -E 's#https?://(deb|security)\.debian\.org#https://mirrors.cloud.tencent.com#g' /etc/apt/sources.list.d/debian.sources; \
    elif [ -f /etc/apt/sources.list ]; then \
      sed -i -E 's#https?://(deb|security)\.debian\.org#https://mirrors.cloud.tencent.com#g' /etc/apt/sources.list; \
    fi; \
    apt-get update; \
    apt-get install -y --no-install-recommends ca-certificates curl tzdata; \
    rm -rf /var/lib/apt/lists/*

COPY --from=build /out/healthcare-server /usr/local/bin/healthcare-server

EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=5 \
  CMD curl -fsS "http://127.0.0.1:${HTTP_PORT:-8080}/${SERVER_BASE_PATH:-healthcare}/healthz" || exit 1

ENTRYPOINT ["/usr/local/bin/healthcare-server"]
