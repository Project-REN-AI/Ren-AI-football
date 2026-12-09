// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * In-memory {@link DataProvider} that the test feeds: it describes each competition the test
 * provides, fails with the failure the test sets for a code, and does not know any other code.
 */
public final class FakeDataProvider implements DataProvider {

  /** The failure of a code the test neither provided nor made fail. */
  public static final String UNKNOWN = "unknown-competition";

  private final Map<String, ProvidedCompetition> competitions = new HashMap<>();
  private final Map<String, String> failures = new HashMap<>();
  private final Set<String> broken = new HashSet<>();

  @Override
  public synchronized ProvidedCompetition competition(String code) {
    if (broken.contains(code)) {
      throw new UncheckedIOException(new IOException("the test broke " + code));
    }
    String failure = failures.get(code);
    if (failure != null) {
      throw new DataProviderFailure(failure, "the test made " + code + " fail");
    }
    ProvidedCompetition competition = competitions.get(code);
    if (competition == null) {
      throw new DataProviderFailure(UNKNOWN, "the test provided no competition " + code);
    }
    return competition;
  }

  /** Makes the Data Provider describe {@code code} as {@code competition}. */
  public synchronized void provide(String code, ProvidedCompetition competition) {
    failures.remove(code);
    broken.remove(code);
    competitions.put(code, competition);
  }

  /** Makes the Data Provider fail with {@code failure} for {@code code}. */
  public synchronized void makeFail(String code, String failure) {
    competitions.remove(code);
    broken.remove(code);
    failures.put(code, failure);
  }

  /**
   * Makes the Data Provider break for {@code code} with an {@link UncheckedIOException}, a failure
   * its contract does not describe.
   */
  public synchronized void breakDown(String code) {
    competitions.remove(code);
    failures.remove(code);
    broken.add(code);
  }

  /** Makes the Data Provider stop knowing {@code code}. */
  public synchronized void forget(String code) {
    competitions.remove(code);
    failures.remove(code);
    broken.remove(code);
  }

  /** Forgets every competition and failure, as a new Data Provider. */
  public synchronized void clear() {
    competitions.clear();
    failures.clear();
    broken.clear();
  }
}
