// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.id;

import ai.renai.scout.catalog.domain.IdGenerator;
import ai.renai.scout.catalog.domain.IdGeneratorContract;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.TestSeed;
import java.time.Instant;

class UuidV7GeneratorContractTest extends IdGeneratorContract {

  @Override
  protected IdGenerator newIdGenerator() {
    return new UuidV7Generator(
        new FakeClock(Instant.parse("2026-12-08T12:00:00Z")), TestSeed.random());
  }
}
