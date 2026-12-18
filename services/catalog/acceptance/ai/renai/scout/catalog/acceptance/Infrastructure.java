// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.acceptance;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

@Tag("integration")
final class Infrastructure {

  static final String CATALOG_ROLE = "catalog";
  static final String INGESTION_TOPIC = "ingestion.batch.ingested";

  private static final Path COMPOSE_FILE = Path.of("..", "..", "compose.yaml");
  private static final Path POSTGRES_INIT_SCRIPT = Path.of("compose", "postgres-init.sql");
  private static final int REDIS_PORT = 6379;
  private static final int WIREMOCK_PORT = 8080;

  private static Infrastructure instance;

  private final PostgreSQLContainer postgres;
  private final GenericContainer<?> redis;
  private final KafkaBroker kafka;
  private final GenericContainer<?> wireMock;

  private Infrastructure() {
    JsonNode compose = readCompose();
    postgres =
        new PostgreSQLContainer(
                DockerImageName.parse(image(compose, "postgres"))
                    .asCompatibleSubstituteFor("postgres"))
            .withEnv("POSTGRES_HOST_AUTH_METHOD", "trust")
            .withCopyFileToContainer(
                MountableFile.forHostPath(POSTGRES_INIT_SCRIPT),
                "/docker-entrypoint-initdb.d/catalog.sql");
    redis =
        new GenericContainer<>(DockerImageName.parse(image(compose, "redis")))
            .withExposedPorts(REDIS_PORT);
    kafka = new KafkaBroker(image(compose, "kafka"));
    wireMock =
        new GenericContainer<>(DockerImageName.parse(image(compose, "wiremock")))
            .withExposedPorts(WIREMOCK_PORT)
            .waitingFor(Wait.forHttp("/__admin/health").forStatusCode(200));
  }

  static synchronized Infrastructure started() {
    if (instance == null) {
      Infrastructure infrastructure = new Infrastructure();
      Startables.deepStart(
              infrastructure.postgres,
              infrastructure.redis,
              infrastructure.kafka,
              infrastructure.wireMock)
          .join();
      infrastructure.kafka.createTopic(INGESTION_TOPIC);
      instance = infrastructure;
    }
    return instance;
  }

  String catalogJdbcUrl() {
    return "jdbc:postgresql://"
        + postgres.getHost()
        + ":"
        + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
        + "/"
        + CATALOG_ROLE;
  }

  String redisHost() {
    return redis.getHost();
  }

  int redisPort() {
    return redis.getMappedPort(REDIS_PORT);
  }

  String kafkaBootstrapServers() {
    return kafka.bootstrapServers();
  }

  KafkaBroker broker() {
    return kafka;
  }

  String wireMockUrl() {
    return "http://" + wireMock.getHost() + ":" + wireMock.getMappedPort(WIREMOCK_PORT);
  }

  private static JsonNode readCompose() {
    try {
      return new YAMLMapper().readTree(Files.readString(COMPOSE_FILE));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String image(JsonNode compose, String service) {
    JsonNode image = compose.path("services").path(service).path("image");
    if (!image.isString()) {
      throw new IllegalArgumentException("service " + service + " has no image in compose.yaml");
    }
    return image.stringValue();
  }
}
