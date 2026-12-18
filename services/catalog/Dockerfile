# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM scratch AS maven-home

FROM eclipse-temurin:25.0.5.1_2-jdk-alpine-3.24@sha256:22edbb1021420ae6e248519d1af07577742314d67d4c60fcbb2e285b7e47fa78 AS build
WORKDIR /src/services/catalog
COPY contracts/ingestion/ingestion-batch-ingested.schema.json /src/contracts/ingestion/
COPY contracts/statsbomb-open-data/lineups.schema.json /src/contracts/statsbomb-open-data/
COPY services/catalog/ ./
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=bind,from=maven-home,target=/maven-home \
    cp -a /maven-home/. /root/.m2/ \
    && ./mvnw --batch-mode --no-transfer-progress -DskipTests package \
    && cp target/catalog-*.jar /tmp/catalog.jar

FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
WORKDIR /app
COPY --from=build /tmp/catalog.jar catalog.jar
USER nobody
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/catalog.jar"]
