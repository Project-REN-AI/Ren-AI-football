// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.IdGenerator;
import ai.renai.scout.catalog.domain.IdGeneratorContract;

class FakeIdGeneratorContractTest extends IdGeneratorContract {

  @Override
  protected IdGenerator newIdGenerator() {
    return new FakeIdGenerator();
  }
}
