# syntax=docker/dockerfile:1
# Toolchain and sources of the browser demo. Build context is the repo root, so services/ and gradle/ are reachable.
FROM container-registry.oracle.com/graalvm/native-image:25i6-25.0.5.1-ol10-20261124 AS graalvm

FROM node:26.15.1-trixie-slim AS npm
WORKDIR /npm
COPY web-demo/package.json web-demo/package-lock.json ./
RUN npm ci --omit=dev --ignore-scripts --no-audit --no-fund

# Web Image assembles its output with Binaryen's wasm-as.
FROM graalvm AS binaryen
ARG TARGETARCH
ARG BINARYEN=version_134.a
RUN set -eu; \
    case "$TARGETARCH" in \
        arm64) arch=aarch64; sum=9dee1c7735f4aaff2a18bd62b6087147f49dff66e709de436ffa7560a208c4df ;; \
        amd64) arch=x86_64; sum=1d36402f83ccef82f7d53ed5cc4a1f55b73b4e9e141e469397cdcdc33d46f6dd ;; \
        *) echo "unsupported architecture: $TARGETARCH" >&2; exit 1 ;; \
    esac; \
    curl -sSfL -o /tmp/binaryen.tar.gz \
        "https://github.com/WebAssembly/binaryen/releases/download/$BINARYEN/binaryen-$BINARYEN-$arch-linux.tar.gz"; \
    echo "$sum  /tmp/binaryen.tar.gz" | sha256sum -c -; \
    tar xzf /tmp/binaryen.tar.gz -C /usr/local --strip-components=1 "binaryen-$BINARYEN/bin/wasm-as"

FROM graalvm
COPY --from=binaryen /usr/local/bin/wasm-as /usr/local/bin/
COPY --from=npm /npm/node_modules /npm/node_modules
WORKDIR /work
COPY . .
ENTRYPOINT ["web-demo/build.sh"]
