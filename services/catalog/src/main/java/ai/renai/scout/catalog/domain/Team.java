// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A club or national team, the same in every {@link Season} and {@link Competition} it plays,
 * identified by the Ren Football {@code id}, with every {@link TeamName} it has had, the oldest
 * first.
 */
public record Team(UUID id, List<TeamName> names) {

  /**
   * Accepts only {@code names} where each one ends when the next starts and only the last, the
   * current name, is open.
   *
   * @throws IllegalArgumentException if {@code names} is empty, or a name does not end when the
   *     next starts, or the last name has an end
   */
  public Team {
    names = List.copyOf(names);
    if (!follow(names)) {
      throw new IllegalArgumentException(
          "team " + id + " needs names that follow one another up to an open one, got " + names);
    }
  }

  private static boolean follow(List<TeamName> names) {
    if (names.isEmpty() || names.getLast().until() != null) {
      return false;
    }
    for (int i = 1; i < names.size(); i++) {
      if (!names.get(i).since().equals(names.get(i - 1).until())) {
        return false;
      }
    }
    return true;
  }

  /** Returns the team with {@code id} whose only name is {@code name}, in force {@code since}. */
  public static Team named(UUID id, String name, Instant since) {
    return new Team(id, List.of(new TeamName(name, since, null)));
  }

  /** Returns the name the team has now, the only one without an end. */
  public TeamName currentName() {
    return names.getLast();
  }

  /** Returns every name the team had before the current one, the latest first. */
  public List<TeamName> formerNames() {
    return names.subList(0, names.size() - 1).reversed();
  }

  /**
   * Returns the name in force at {@code instant} or, when the instant is before the first name, the
   * first name.
   */
  public String nameAt(Instant instant) {
    return names.stream()
        .filter(name -> name.inForceAt(instant))
        .findFirst()
        .orElseGet(names::getFirst)
        .name();
  }

  /**
   * Returns the team named {@code name} from {@code at}: the same team when it already has that
   * name; otherwise the current name ends at {@code at} and {@code name} starts then or, when the
   * current name started at {@code at}, {@code name} takes its place.
   *
   * @throws IllegalArgumentException if {@code name} is blank or {@code at} is before the start of
   *     the current name
   */
  public Team renamed(String name, Instant at) {
    TeamName current = currentName();
    if (current.name().equals(name)) {
      return this;
    }
    if (at.isBefore(current.since())) {
      throw new IllegalArgumentException(
          "team "
              + id
              + " cannot be renamed at "
              + at
              + ", before its current name started at "
              + current.since());
    }
    List<TeamName> renamed = new ArrayList<>(names.subList(0, names.size() - 1));
    if (at.isAfter(current.since())) {
      renamed.add(new TeamName(current.name(), current.since(), at));
    }
    renamed.add(new TeamName(name, at, null));
    return new Team(id, renamed);
  }
}
