FROM --platform=$BUILDPLATFORM node:26-bookworm-slim AS web-build
WORKDIR /workspace
ARG VITE_DEMO_MODE=false
ENV VITE_DEMO_MODE=${VITE_DEMO_MODE}
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml .npmrc ./
RUN node -p 'require("./package.json").version || ""' > /tmp/package-version \
    && PNPM_SPEC="$(node -p 'require("./package.json").packageManager || "pnpm@10"')" \
    && npm install -g "${PNPM_SPEC}"
COPY apps/web/package.json apps/web/package.json
RUN pnpm install --frozen-lockfile
COPY apps/web apps/web
COPY apps/server/src/main/resources/role-permissions.json apps/server/src/main/resources/role-permissions.json
COPY apps/server/src/main/resources/catalog apps/server/src/main/resources/catalog
RUN pnpm build

FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk-noble AS server-build
WORKDIR /workspace
COPY apps/server apps/server
COPY docs/openapi docs/openapi
COPY --from=web-build /workspace/apps/web/dist/client apps/server/src/main/resources/static
RUN cd apps/server && ./mvnw -q -DskipTests package \
    && JAR_PATH="$(ls -t target/humite-*.jar | grep -vE -- '-(sources|javadoc)\.jar$' | head -n 1)" \
    && test -n "${JAR_PATH}" && test -s "${JAR_PATH}" \
    && cp "${JAR_PATH}" /tmp/humite.jar

FROM eclipse-temurin:21-jre-noble
RUN apt-get update \
    && apt-get install --yes --no-install-recommends curl ca-certificates openssl \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /app /library/main /var/lib/humite/fonts /var/lib/humite/content/articles /var/lib/humite/content/vault /var/lib/humite/keys /tmp/humite \
    && chown -R 1000:1000 /app /library /var/lib/humite /tmp/humite \
    && chmod -R 0775 /library /var/lib/humite /tmp/humite
WORKDIR /app
COPY --chmod=0755 docker/entrypoint.sh /app/entrypoint.sh
COPY --chmod=0644 --from=server-build /tmp/humite.jar /app/humite.jar
COPY --from=web-build /tmp/package-version /tmp/package-version
ARG HUMITE_VERSION=""
LABEL org.opencontainers.image.version="${HUMITE_VERSION}"
RUN VERSION_TO_WRITE="${HUMITE_VERSION}" \
    && if [ -z "${VERSION_TO_WRITE}" ] && [ -s /tmp/package-version ]; then VERSION_TO_WRITE="$(tr -d '\r\n' < /tmp/package-version)"; fi \
    && rm -f /tmp/package-version \
    && if [ -n "${VERSION_TO_WRITE}" ]; then printf '%s\n' "${VERSION_TO_WRITE}" > /app/VERSION && chmod 0644 /app/VERSION; fi
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Djava.io.tmpdir=/tmp/humite"
USER 1000:1000
ENTRYPOINT ["/app/entrypoint.sh"]
