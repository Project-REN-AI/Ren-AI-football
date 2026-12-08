// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.persistence;

import ai.renai.scout.example.domain.GreetingStore;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

/**
 * {@link GreetingStore} over a Postgres database; creates its {@code greetings} table if missing.
 */
public final class PostgresGreetingStore implements GreetingStore {

  private static final String CREATE_TABLE =
      "create table if not exists greetings"
          + " (id bigint generated always as identity primary key, message text not null)";

  private final DataSource dataSource;

  /**
   * Keeps greetings in the database {@code dataSource} connects to.
   *
   * @throws IllegalStateException if the {@code greetings} table cannot be created
   */
  public PostgresGreetingStore(DataSource dataSource) {
    this.dataSource = dataSource;
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement()) {
      statement.execute(CREATE_TABLE);
    } catch (SQLException e) {
      throw new IllegalStateException("could not create the greetings table", e);
    }
  }

  @Override
  public void save(String message) {
    try (Connection connection = dataSource.getConnection();
        PreparedStatement insert =
            connection.prepareStatement("insert into greetings (message) values (?)")) {
      insert.setString(1, message);
      insert.executeUpdate();
    } catch (SQLException e) {
      throw new IllegalStateException("could not save a greeting", e);
    }
  }

  @Override
  public List<String> messages() {
    try (Connection connection = dataSource.getConnection();
        Statement select = connection.createStatement();
        ResultSet rows = select.executeQuery("select message from greetings order by id")) {
      List<String> messages = new ArrayList<>();
      while (rows.next()) {
        messages.add(rows.getString("message"));
      }
      return messages;
    } catch (SQLException e) {
      throw new IllegalStateException("could not read the greetings", e);
    }
  }
}
