# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM scratch AS maven-home

FROM eclipse-temurin:27-jdk-alpine-3.24@sha256:3ce6707ba035480069ff65d12265a8806d74fe9fd761987d183dd86362def451 AS build
WORKDIR /src
COPY services/java-example/ ./
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=bind,from=maven-home,target=/maven-home \
    cp -a /maven-home/. /root/.m2/ \
    && ./mvnw --batch-mode --no-transfer-progress -DskipTests package \
    && cp target/java-example-*.jar /tmp/java-example.jar

FROM eclipse-temurin:27-jre-alpine-3.24@sha256:51f686a5322c0b762dff27e8e94b4b6582d7e71321d3a23b1f3c53b4078aabc5
WORKDIR /app
COPY --from=build /tmp/java-example.jar java-example.jar
USER nobody
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/java-example.jar"]
