FROM gradle:9.7.1-jdk25 AS build
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts ./
COPY naming naming
COPY src/main src/main
# In 1 GB, since a NAS may have little memory to spare: one Java with a small heap and only its quick compiler.
ENV JAVA_OPTS="-Xms64m -Xmx448m -XX:MaxMetaspaceSize=320m -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
RUN gradle --no-daemon --no-watch-fs --max-workers=1 -Pkotlin.compiler.execution.strategy=in-process \
    "-Dorg.gradle.jvmargs=$JAVA_OPTS" installDist

FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S -g 10001 yonto \
    && adduser -S -D -H -u 10001 -G yonto yonto \
    && rm -rf /media/*
COPY --from=build /src/build/install/yonto-media-server /opt/yonto-media-server
# SQLite's library, which would else be unpacked into /tmp at each start, and a container can be without one.
RUN unzip -q -j /opt/yonto-media-server/lib/sqlite-jdbc-*.jar "org/sqlite/native/Linux-Musl/$(uname -m)/*" -d /opt/yonto-media-server/native \
    && chmod 755 /opt/yonto-media-server/native/*
ENV YONTO_MEDIA_SERVER_OPTS=-Dorg.sqlite.lib.path=/opt/yonto-media-server/native
USER yonto
ENV MEDIA_DIR=/media PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=60s --timeout=5s --start-period=10s CMD wget -q -O /dev/null "http://${HOST:-127.0.0.1}:$PORT/health"
ENTRYPOINT ["/opt/yonto-media-server/bin/yonto-media-server"]
