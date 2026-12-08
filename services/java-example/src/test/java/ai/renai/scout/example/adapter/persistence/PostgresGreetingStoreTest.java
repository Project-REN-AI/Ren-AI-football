// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.example.domain.GreetingStore;
import ai.renai.scout.example.support.ComposeFile;
import ai.renai.scout.example.support.GreetingStoreContract;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@Tag("integration")
@Testcontainers
class PostgresGreetingStoreTest extends GreetingStoreContract {

  @Container
  static final PostgreSQLContainer postgres =
      new PostgreSQLContainer(
          DockerImageName.parse(ComposeFile.root().image("postgres"))
              .asCompatibleSubstituteFor("postgres"));

  @Override
  protected GreetingStore newGreetingStore() {
    String database = "greeting_store_" + UUID.randomUUID().toString().replace("-", "");
    try (Connection connection = dataSource(postgres.getDatabaseName()).getConnection();
        Statement statement = connection.createStatement()) {
      statement.execute("create database " + database);
    } catch (SQLException e) {
      throw new IllegalStateException("could not create database " + database, e);
    }
    return new PostgresGreetingStore(dataSource(database));
  }

  @Test
  void failsWhenItCannotReachItsDatabase() {
    PGSimpleDataSource missingDatabase = dataSource("missing_database");

    assertThatThrownBy(() -> new PostgresGreetingStore(missingDatabase))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("could not create the greetings table")
        .hasCauseInstanceOf(SQLException.class);
  }

  private static PGSimpleDataSource dataSource(String database) {
    PGSimpleDataSource dataSource = new PGSimpleDataSource();
    dataSource.setServerNames(new String[] {postgres.getHost()});
    dataSource.setPortNumbers(
        new int[] {postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)});
    dataSource.setDatabaseName(database);
    dataSource.setUser(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());
    return dataSource;
  }
}
