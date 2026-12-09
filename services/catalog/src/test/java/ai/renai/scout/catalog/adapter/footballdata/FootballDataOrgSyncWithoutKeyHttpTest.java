// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.support.CatalogSyncManagement;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catalog-sync.competitions=PL",
      "football-data.api-key=",
      "football-data.base-url=http://127.0.0.1:9/v4"
    })
@Import({
  FakeCatalogLock.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class
})
class FootballDataOrgSyncWithoutKeyHttpTest {

  @LocalManagementPort private int managementPort;

  @Test
  void serviceStartsAndSyncFailsTheCompetitionWithMissingCredentials()
      throws IOException, InterruptedException {
    CatalogSyncManagement management = new CatalogSyncManagement(managementPort);

    Map<String, Object> sync = management.finished(management.startSync());

    assertThat(sync.get("outcomes"))
        .isEqualTo(
            List.of(
                Map.of("competition", "PL", "status", "FAILED", "failure", "missing-credentials")));
  }
}
