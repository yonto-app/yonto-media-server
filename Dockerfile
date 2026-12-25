FROM gradle:9.7.1-jdk25 AS build
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts ./
COPY naming naming
COPY src/main src/main
RUN gradle --no-daemon installDist

FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S -g 10001 yonto \
    && adduser -S -D -H -u 10001 -G yonto yonto \
    && rm -rf /media/*
COPY --from=build /src/build/install/yonto-media-server /opt/yonto-media-server
USER yonto
ENV MEDIA_DIR=/media PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=60s --timeout=5s --start-period=10s CMD wget -q -O /dev/null "http://${HOST:-127.0.0.1}:$PORT/health"
ENTRYPOINT ["/opt/yonto-media-server/bin/yonto-media-server"]
