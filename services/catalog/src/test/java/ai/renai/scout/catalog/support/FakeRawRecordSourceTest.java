// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.RawRecordSource;
import ai.renai.scout.catalog.domain.SourceEdition;

class FakeRawRecordSourceTest extends RawRecordSourceContract {

  @Override
  protected RawRecordSource keeping(
      SourceEdition edition,
      ExternalReference firstReference,
      RawMatch first,
      ExternalReference secondReference,
      RawMatch second) {
    FakeRawRecordSource source = new FakeRawRecordSource();
    source.keep(edition, firstReference, first);
    source.keep(edition, secondReference, second);
    return source;
  }

  @Override
  protected RawRecordSource keepingNothing() {
    return new FakeRawRecordSource();
  }

  @Override
  protected RawRecordSource unreadable() {
    FakeRawRecordSource source = new FakeRawRecordSource();
    source.breakDown(new RawRecordFailure("unreachable", "the ingestion did not answer"));
    return source;
  }
}
