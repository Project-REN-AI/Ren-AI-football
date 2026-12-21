// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * The Postgres of the Compose file, initialized by the same script that creates the {@code catalog}
 * role and database there.
 */
@Tag("integration")
public final class CatalogPostgres {

  /** The role the service connects as, created by the initialization script. */
  public static final String ROLE = "catalog";

  private static final Path INIT_SCRIPT = Path.of("compose", "postgres-init.sql");

  private final PostgreSQLContainer postgres;

  /** Creates the postgres, not started yet. */
  public CatalogPostgres() {
    postgres =
        new PostgreSQLContainer(
                DockerImageName.parse(ComposeFile.root().image("postgres"))
                    .asCompatibleSubstituteFor("postgres"))
            .withEnv("POSTGRES_HOST_AUTH_METHOD", "trust")
            .withCopyFileToContainer(
                MountableFile.forHostPath(INIT_SCRIPT), "/docker-entrypoint-initdb.d/catalog.sql");
  }

  /** Returns the postgres, for the test to start and stop. */
  public PostgreSQLContainer container() {
    return postgres;
  }

  /** Returns the JDBC URL of {@code database}. */
  public String jdbcUrl(String database) {
    return "jdbc:postgresql://"
        + postgres.getHost()
        + ":"
        + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
        + "/"
        + database;
  }

  /** Returns a data source that connects to {@code database} as {@code role}. */
  public PGSimpleDataSource dataSource(String database, String role) {
    PGSimpleDataSource dataSource = new PGSimpleDataSource();
    dataSource.setUrl(jdbcUrl(database));
    dataSource.setUser(role);
    return dataSource;
  }

  /** Creates a new, empty database owned by the {@code catalog} role and returns its name. */
  public String newDatabase() {
    String database = "catalog_" + UUID.randomUUID().toString().replace("-", "");
    try (Connection connection =
            dataSource(postgres.getDatabaseName(), postgres.getUsername()).getConnection();
        Statement statement = connection.createStatement()) {
      statement.execute("create database " + database + " owner " + ROLE);
    } catch (SQLException e) {
      throw new IllegalStateException("could not create database " + database, e);
    }
    return database;
  }

  /**
   * Applies the Flyway migrations of the service to {@code database}, as the {@code catalog} role.
   */
  public void migrate(String database) {
    Flyway.configure().dataSource(dataSource(database, ROLE)).load().migrate();
  }

  /**
   * Applies the Flyway migrations of the service up to the version {@code target} to {@code
   * database}, as the {@code catalog} role.
   */
  public void migrate(String database, String target) {
    Flyway.configure().dataSource(dataSource(database, ROLE)).target(target).load().migrate();
  }
}
