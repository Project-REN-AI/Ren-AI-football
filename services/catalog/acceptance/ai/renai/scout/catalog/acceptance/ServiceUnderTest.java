// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.acceptance;

import ai.renai.scout.catalog.CatalogApplication;
import io.cucumber.spring.CucumberContextConfiguration;
import java.util.List;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@CucumberContextConfiguration
@SpringBootTest(classes = CatalogApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class ServiceUnderTest {

  static final String FOOTBALL_DATA_KEY = "acceptance-key";

  static final List<MappedEdition> EDITIONS =
      List.of(
          new MappedEdition(43, 106, "WC", 2022),
          new MappedEdition(43, 51, "WC", 1974),
          new MappedEdition(43, 270, "WC", 1962));

  static final List<TeamAlias> TEAM_ALIASES =
      List.of(new TeamAlias("South Korea", "Korea Republic"));

  @DynamicPropertySource
  static void connectToTheInfrastructure(DynamicPropertyRegistry properties) {
    Infrastructure infrastructure = Infrastructure.started();
    properties.add("spring.autoconfigure.exclude", () -> "");
    properties.add("spring.datasource.url", infrastructure::catalogJdbcUrl);
    properties.add("spring.datasource.username", () -> Infrastructure.CATALOG_ROLE);
    properties.add("spring.data.redis.host", infrastructure::redisHost);
    properties.add("spring.data.redis.port", infrastructure::redisPort);
    properties.add("spring.kafka.bootstrap-servers", infrastructure::kafkaBootstrapServers);
    properties.add("football-data.base-url", () -> infrastructure.wireMockUrl() + "/v4");
    properties.add("football-data.api-key", () -> FOOTBALL_DATA_KEY);
    properties.add("catalog-sync.competitions", () -> "WC");
    properties.add("ingestion.api.base-url", infrastructure::wireMockUrl);
    for (int i = 0; i < EDITIONS.size(); i++) {
      MappedEdition edition = EDITIONS.get(i);
      String prefix = "match-link.editions[" + i + "].";
      properties.add(prefix + "statsbomb-competition", edition::statsBombCompetition);
      properties.add(prefix + "statsbomb-season", edition::statsBombSeason);
      properties.add(prefix + "competition", edition::competition);
      properties.add(prefix + "year", edition::year);
    }
    for (int i = 0; i < TEAM_ALIASES.size(); i++) {
      TeamAlias alias = TEAM_ALIASES.get(i);
      String prefix = "match-link.team-aliases[" + i + "].";
      properties.add(prefix + "statsbomb", alias::statsBomb);
      properties.add(prefix + "catalog", alias::catalog);
    }
  }

  record MappedEdition(
      long statsBombCompetition, long statsBombSeason, String competition, int year) {}

  record TeamAlias(String statsBomb, String catalog) {}
}
