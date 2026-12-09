// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.DataProviderUnavailableError;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * In-memory {@link DataProvider} that the test feeds: it describes each competition the test
 * provides, fails with the failure the test sets for a code, and does not know any other code.
 * While the test keeps its circuit open, it refuses every call with {@link
 * DataProviderUnavailableError}.
 */
public final class FakeDataProvider implements DataProvider {

  /** The failure of a code the test neither provided nor made fail. */
  public static final String UNKNOWN = "unknown-competition";

  /** The failure of the code whose call opens the circuit. */
  public static final String TRIPPED = "server-error";

  private final Map<String, ProvidedCompetition> competitions = new HashMap<>();
  private final Map<String, String> failures = new HashMap<>();
  private final Set<String> broken = new HashSet<>();
  private boolean circuitOpen;
  private Optional<String> tripsCircuit = Optional.empty();

  @Override
  public synchronized ProvidedCompetition competition(String code) {
    if (circuitOpen) {
      throw new DataProviderUnavailableError("the test opened the circuit before " + code);
    }
    if (tripsCircuit.filter(code::equals).isPresent()) {
      circuitOpen = true;
      throw new DataProviderFailure(TRIPPED, "the failure of " + code + " opened the circuit");
    }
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

  @Override
  public synchronized boolean acceptsCalls() {
    return !circuitOpen;
  }

  /** Opens the circuit of the Data Provider, so that it refuses every call from now on. */
  public synchronized void openCircuit() {
    circuitOpen = true;
  }

  /**
   * Makes the Data Provider fail with {@link #TRIPPED} when it is asked for {@code code} and open
   * its circuit on that failure, so that it refuses every later call.
   */
  public synchronized void tripCircuitOn(String code) {
    tripsCircuit = Optional.of(code);
  }

  /** Closes the circuit of the Data Provider, so that it answers again. */
  public synchronized void closeCircuit() {
    circuitOpen = false;
    tripsCircuit = Optional.empty();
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

  /** Forgets every competition and failure and closes the circuit, as a new Data Provider. */
  public synchronized void clear() {
    competitions.clear();
    failures.clear();
    broken.clear();
    closeCircuit();
  }
}
