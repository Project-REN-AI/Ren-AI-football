// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogWriteConflict;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.DatedMatch;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.PlayerSquadMembership;
import ai.renai.scout.catalog.domain.ReferencedEntity;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SquadMembership;
import ai.renai.scout.catalog.domain.Team;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/** In-memory {@link CatalogStore}. */
public final class FakeCatalogStore implements CatalogStore {

  private static final Comparator<Competition> BY_NAME_THEN_ID =
      Comparator.comparing(Competition::name).thenComparing(c -> c.id().toString());
  private static final Comparator<Season> LATEST_START_FIRST_THEN_ID =
      Comparator.comparing(Season::startDate).reversed().thenComparing(s -> s.id().toString());
  private static final Comparator<Team> BY_CURRENT_NAME_THEN_ID =
      Comparator.comparing((Team t) -> t.currentName().name())
          .thenComparing(t -> t.id().toString());
  private static final Comparator<SquadMembership> BY_PLAYER_NAME_THEN_ID =
      Comparator.comparing((SquadMembership m) -> m.player().name())
          .thenComparing(m -> m.player().id().toString());
  private static final Comparator<PlayerSquadMembership> LATEST_SEASON_FIRST_THEN_TEAM =
      Comparator.comparing((PlayerSquadMembership m) -> m.season().startDate())
          .reversed()
          .thenComparing(PlayerSquadMembership::teamName)
          .thenComparing(m -> m.team().toString())
          .thenComparing(m -> m.season().id().toString());
  private static final Comparator<Match> BY_START_THEN_ID =
      Comparator.comparing(Match::startsAt).thenComparing(m -> m.id().toString());
  private static final PageRequest ALL = new PageRequest(0, Integer.MAX_VALUE);

  private Entities<Competition> competitionTable = new Entities<>();
  private Entities<Season> seasonTable = new Entities<>();
  private Entities<Team> teamTable = new Entities<>();
  private Set<SeasonTeam> seasonTeams = new HashSet<>();
  private Entities<Match> matchTable = new Entities<>();
  private Entities<Player> playerTable = new Entities<>();
  private Map<SquadKey, SquadMembership> squadMemberships = new LinkedHashMap<>();
  private Set<BroughtMembership> broughtMemberships = new HashSet<>();
  private int conflictsToCome;
  private int depth;

  @Override
  public synchronized <T> T atomically(Supplier<T> changes) {
    Entities<Competition> competitionsBefore = competitionTable.copy();
    Entities<Season> seasonsBefore = seasonTable.copy();
    Entities<Team> teamsBefore = teamTable.copy();
    Set<SeasonTeam> seasonTeamsBefore = new HashSet<>(seasonTeams);
    Entities<Match> matchesBefore = matchTable.copy();
    Entities<Player> playersBefore = playerTable.copy();
    Map<SquadKey, SquadMembership> squadMembershipsBefore = new LinkedHashMap<>(squadMemberships);
    Set<BroughtMembership> broughtMembershipsBefore = new HashSet<>(broughtMemberships);
    boolean kept = false;
    if (depth == 0 && conflictsToCome > 0) {
      conflictsToCome--;
      throw new CatalogWriteConflict(
          "the fake gave up the changes", new IllegalStateException("conflictNext"));
    }
    depth++;
    try {
      T result = changes.get();
      kept = true;
      return result;
    } finally {
      depth--;
      if (!kept) {
        competitionTable = competitionsBefore;
        seasonTable = seasonsBefore;
        teamTable = teamsBefore;
        seasonTeams = seasonTeamsBefore;
        matchTable = matchesBefore;
        playerTable = playersBefore;
        squadMemberships = squadMembershipsBefore;
        broughtMemberships = broughtMembershipsBefore;
      }
    }
  }

  @Override
  public synchronized <T> T snapshot(Supplier<T> reads) {
    return reads.get();
  }

  @Override
  public synchronized void saveCompetition(Competition competition, ExternalReference reference) {
    competitionTable.save(competition.id(), competition, reference);
  }

  @Override
  public synchronized Optional<Competition> competition(UUID id) {
    return competitionTable.byId(id);
  }

  @Override
  public synchronized Optional<Competition> competitionReferencedBy(ExternalReference reference) {
    return competitionTable.referencedBy(reference);
  }

  @Override
  public synchronized Page<Competition> competitions(PageRequest request) {
    return competitionTable.page(c -> true, BY_NAME_THEN_ID, request);
  }

  @Override
  public synchronized void saveSeason(Season season, ExternalReference reference) {
    seasonTable.save(season.id(), season, reference);
  }

  @Override
  public synchronized Optional<Season> season(UUID id) {
    return seasonTable.byId(id);
  }

  @Override
  public synchronized Optional<Season> seasonReferencedBy(ExternalReference reference) {
    return seasonTable.referencedBy(reference);
  }

  @Override
  public synchronized Page<Season> seasons(UUID competition, PageRequest request) {
    return seasonTable.page(
        s -> s.competition().equals(competition), LATEST_START_FIRST_THEN_ID, request);
  }

  @Override
  public synchronized void saveTeam(Team team, ExternalReference reference) {
    teamTable.save(team.id(), team, reference);
  }

  @Override
  public synchronized Optional<Team> team(UUID id) {
    return teamTable.byId(id);
  }

  @Override
  public synchronized Optional<Team> teamReferencedBy(ExternalReference reference) {
    return teamTable.referencedBy(reference);
  }

  @Override
  public synchronized void addTeamToSeason(UUID season, UUID team) {
    seasonTeams.add(new SeasonTeam(season, team));
  }

  @Override
  public synchronized Page<Team> teams(UUID season, PageRequest request) {
    return teamTable.page(
        t -> seasonTeams.contains(new SeasonTeam(season, t.id())),
        BY_CURRENT_NAME_THEN_ID,
        request);
  }

  @Override
  public synchronized List<Season> seasonsOf(UUID team) {
    return seasonTable
        .page(
            s -> seasonTeams.contains(new SeasonTeam(s.id(), team)),
            LATEST_START_FIRST_THEN_ID,
            ALL)
        .items();
  }

  @Override
  public synchronized void savePlayer(Player player, ExternalReference reference) {
    playerTable.save(player.id(), player, reference);
  }

  @Override
  public synchronized Optional<Player> player(UUID id) {
    return playerTable.byId(id);
  }

  @Override
  public synchronized Optional<Player> playerReferencedBy(ExternalReference reference) {
    return playerTable.referencedBy(reference);
  }

  @Override
  public synchronized void saveSquadMembership(SquadMembership membership) {
    if (playerTable.byId(membership.player().id()).isEmpty()
        || teamTable.byId(membership.team()).isEmpty()
        || seasonTable.byId(membership.season()).isEmpty()) {
      throw new IllegalArgumentException(membership + " is of an unsaved player, team or season");
    }
    squadMemberships.put(
        new SquadKey(membership.player().id(), membership.team(), membership.season()), membership);
  }

  @Override
  public synchronized List<SquadMembership> replaceMatchSquads(
      DatedMatch match, List<SquadMembership> squad) {
    return replace(match.reference(), match, squad);
  }

  @Override
  public synchronized List<SquadMembership> removeMatchSquads(ExternalReference match) {
    return replace(match, null, List.of());
  }

  private List<SquadMembership> replace(
      ExternalReference match, @Nullable DatedMatch dated, List<SquadMembership> squad) {
    return atomically(() -> {
      Set<SquadKey> touched = new HashSet<>();
      broughtMemberships.removeIf(brought -> {
        boolean ofMatch = brought.match().reference().equals(match);
        if (ofMatch) {
          touched.add(brought.key());
        }
        return ofMatch;
      });
      final Set<SquadKey> before = new HashSet<>(touched);
      Map<SquadKey, SquadMembership> brought = new LinkedHashMap<>();
      squad.forEach(membership -> brought.put(keyOf(membership), membership));
      for (SquadMembership membership : brought.values()) {
        SquadKey key = keyOf(membership);
        if (!squadMemberships.containsKey(key)) {
          saveSquadMembership(membership);
        }
        broughtMemberships.add(
            new BroughtMembership(
                key,
                Objects.requireNonNull(dated),
                membership.player(),
                membership.shirtNumber(),
                membership.position()));
        touched.add(key);
      }
      touched.stream().map(SquadKey::player).distinct().forEach(this::describeAsTheMostRecent);
      List<SquadKey> takenOut =
          before.stream()
              .filter(key -> broughtMemberships.stream().noneMatch(each -> each.key().equals(key)))
              .toList();
      List<SquadMembership> left = new ArrayList<>();
      for (SquadKey key : takenOut) {
        left.add(withPlayerAsSaved(squadMemberships.remove(key)));
      }
      touched.stream().filter(squadMemberships::containsKey).forEach(this::takeTheMostRecent);
      before.stream()
          .filter(key -> !brought.containsKey(key) && squadMemberships.containsKey(key))
          .forEach(key -> left.add(withPlayerAsSaved(squadMemberships.get(key))));
      return left;
    });
  }

  private void describeAsTheMostRecent(UUID player) {
    List<Player> mostRecentFirst =
        broughtMemberships.stream()
            .filter(brought -> brought.key().player().equals(player))
            .sorted(Comparator.comparing(BroughtMembership::match).reversed())
            .map(BroughtMembership::player)
            .toList();
    playerTable
        .byId(player)
        .ifPresent(saved ->
            playerTable.replace(
                player,
                new Player(
                    player,
                    mostRecentFirst.stream().findFirst().map(Player::name).orElse(saved.name()),
                    mostRecentFirst.stream()
                        .map(Player::dateOfBirth)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse(saved.dateOfBirth()),
                    mostRecentFirst.stream()
                        .map(Player::nationality)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse(saved.nationality()))));
  }

  private void takeTheMostRecent(SquadKey key) {
    List<BroughtMembership> mostRecentFirst =
        broughtMemberships.stream()
            .filter(brought -> brought.key().equals(key))
            .sorted(Comparator.comparing(BroughtMembership::match).reversed())
            .toList();
    SquadMembership saved = squadMemberships.get(key);
    squadMemberships.put(
        key,
        new SquadMembership(
            saved.player(),
            saved.team(),
            saved.season(),
            mostRecentFirst.stream()
                .map(BroughtMembership::shirtNumber)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(saved.shirtNumber()),
            mostRecentFirst.stream()
                .map(BroughtMembership::position)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(saved.position())));
  }

  private static SquadKey keyOf(SquadMembership membership) {
    return new SquadKey(membership.player().id(), membership.team(), membership.season());
  }

  @Override
  public synchronized Page<SquadMembership> squad(UUID team, UUID season, PageRequest request) {
    List<SquadMembership> squad =
        squadMemberships.values().stream()
            .filter(m -> m.team().equals(team) && m.season().equals(season))
            .map(this::withPlayerAsSaved)
            .sorted(BY_PLAYER_NAME_THEN_ID)
            .toList();
    return new Page<>(
        squad.stream().skip(request.offset()).limit(request.limit()).toList(),
        request,
        squad.size());
  }

  @Override
  public synchronized Page<PlayerSquadMembership> playerSquads(UUID player, PageRequest request) {
    List<PlayerSquadMembership> squads =
        squadMemberships.values().stream()
            .filter(m -> m.player().id().equals(player))
            .map(m ->
                new PlayerSquadMembership(
                    m.team(),
                    teamTable.byId(m.team()).orElseThrow().currentName().name(),
                    seasonTable.byId(m.season()).orElseThrow(),
                    m.shirtNumber(),
                    m.position()))
            .sorted(LATEST_SEASON_FIRST_THEN_TEAM)
            .toList();
    return new Page<>(
        squads.stream().skip(request.offset()).limit(request.limit()).toList(),
        request,
        squads.size());
  }

  private SquadMembership withPlayerAsSaved(SquadMembership membership) {
    return new SquadMembership(
        playerTable.byId(membership.player().id()).orElseThrow(),
        membership.team(),
        membership.season(),
        membership.shirtNumber(),
        membership.position());
  }

  @Override
  public synchronized void saveMatch(Match match, ExternalReference reference) {
    matchTable.save(match.id(), match, reference);
  }

  @Override
  public synchronized Optional<Match> match(UUID id) {
    return matchTable.byId(id);
  }

  @Override
  public synchronized Optional<Match> matchReferencedBy(ExternalReference reference) {
    return matchTable.referencedBy(reference);
  }

  @Override
  public synchronized Page<Match> matches(UUID season, PageRequest request) {
    return matchTable.page(m -> m.season().equals(season), BY_START_THEN_ID, request);
  }

  @Override
  public synchronized Optional<ExternalReference> referenceOf(
      Entity entity, UUID id, String dataProvider) {
    return table(entity).referenceOf(id, dataProvider);
  }

  @Override
  public synchronized List<ReferencedEntity> referencedIn(String dataProvider) {
    List<ReferencedEntity> referenced = new ArrayList<>();
    for (Entity entity : Entity.values()) {
      table(entity)
          .referencedIn(dataProvider)
          .forEach((id, shared) -> referenced.add(new ReferencedEntity(entity, id, shared)));
    }
    return referenced;
  }

  @Override
  public synchronized boolean delete(Entity entity, UUID id) {
    if (table(entity).byId(id).isEmpty() || inUse(entity, id)) {
      return false;
    }
    table(entity).remove(id);
    seasonTeams.removeIf(st -> st.season().equals(id) || st.team().equals(id));
    squadMemberships
        .keySet()
        .removeIf(
            key -> key.season().equals(id) || key.team().equals(id) || key.player().equals(id));
    broughtMemberships.removeIf(brought -> !squadMemberships.containsKey(brought.key()));
    return true;
  }

  private boolean inUse(Entity entity, UUID id) {
    return switch (entity) {
      case COMPETITION ->
          seasonTable.page(s -> s.competition().equals(id), LATEST_START_FIRST_THEN_ID, ALL).total()
              > 0;
      case SEASON -> matchTable.page(m -> m.season().equals(id), BY_START_THEN_ID, ALL).total() > 0;
      case TEAM ->
          matchTable
                  .page(
                      m -> m.homeTeam().equals(id) || m.awayTeam().equals(id),
                      BY_START_THEN_ID,
                      ALL)
                  .total()
              > 0;
      case MATCH, PLAYER -> false;
    };
  }

  @Override
  public synchronized void unlink(Entity entity, UUID id, String dataProvider) {
    table(entity).unlink(id, dataProvider);
  }

  @Override
  public synchronized List<SquadMembership> squadMembershipsOf(UUID player) {
    return squadMemberships.values().stream()
        .filter(m -> m.player().id().equals(player))
        .map(this::withPlayerAsSaved)
        .toList();
  }

  private Entities<?> table(Entity entity) {
    return switch (entity) {
      case COMPETITION -> competitionTable;
      case SEASON -> seasonTable;
      case MATCH -> matchTable;
      case TEAM -> teamTable;
      case PLAYER -> playerTable;
    };
  }

  /**
   * Makes the next {@code times} outermost calls to {@link #atomically(Supplier)} give up their
   * changes before running them and throw {@link CatalogWriteConflict}, as a store that gave them
   * up for a concurrent writer does.
   */
  public synchronized void conflictNext(int times) {
    conflictsToCome = times;
  }

  /**
   * Forgets every competition, season, team, player, squad membership, match and reference, as a
   * new store.
   */
  public synchronized void clear() {
    competitionTable = new Entities<>();
    seasonTable = new Entities<>();
    teamTable = new Entities<>();
    seasonTeams = new HashSet<>();
    matchTable = new Entities<>();
    playerTable = new Entities<>();
    squadMemberships = new LinkedHashMap<>();
    broughtMemberships = new HashSet<>();
    conflictsToCome = 0;
  }

  private record SeasonTeam(UUID season, UUID team) {}

  private record SquadKey(UUID player, UUID team, UUID season) {}

  private record BroughtMembership(
      SquadKey key,
      DatedMatch match,
      Player player,
      @Nullable Integer shirtNumber,
      @Nullable String position) {}

  private static final class Entities<E> {

    private final Map<UUID, E> rows = new HashMap<>();
    private final Map<ExternalReference, UUID> references = new HashMap<>();

    Entities<E> copy() {
      Entities<E> copy = new Entities<>();
      copy.rows.putAll(rows);
      copy.references.putAll(references);
      return copy;
    }

    void save(UUID id, E entity, ExternalReference reference) {
      UUID linked = references.get(reference);
      if (linked != null && !linked.equals(id)) {
        throw new IllegalStateException(reference + " is linked to " + linked);
      }
      boolean otherReferenceInTheSameDataProvider =
          references.entrySet().stream()
              .anyMatch(entry ->
                  entry.getValue().equals(id)
                      && entry.getKey().dataProvider().equals(reference.dataProvider())
                      && !entry.getKey().equals(reference));
      if (otherReferenceInTheSameDataProvider) {
        throw new IllegalStateException(id + " has another " + reference.dataProvider() + " id");
      }
      rows.put(id, entity);
      references.put(reference, id);
    }

    void replace(UUID id, E entity) {
      rows.put(id, entity);
    }

    void remove(UUID id) {
      rows.remove(id);
      references.values().removeIf(id::equals);
    }

    void unlink(UUID id, String dataProvider) {
      references
          .entrySet()
          .removeIf(entry ->
              entry.getValue().equals(id) && entry.getKey().dataProvider().equals(dataProvider));
    }

    Optional<ExternalReference> referenceOf(UUID id, String dataProvider) {
      return references.entrySet().stream()
          .filter(entry ->
              entry.getValue().equals(id) && entry.getKey().dataProvider().equals(dataProvider))
          .map(Map.Entry::getKey)
          .findFirst();
    }

    Map<UUID, Boolean> referencedIn(String dataProvider) {
      Map<UUID, Boolean> referenced = new LinkedHashMap<>();
      references.forEach((reference, id) -> {
        if (reference.dataProvider().equals(dataProvider)) {
          referenced.put(id, knownByAnotherDataProvider(id, dataProvider));
        }
      });
      return referenced;
    }

    private boolean knownByAnotherDataProvider(UUID id, String dataProvider) {
      return references.entrySet().stream()
          .anyMatch(entry ->
              entry.getValue().equals(id) && !entry.getKey().dataProvider().equals(dataProvider));
    }

    Optional<E> byId(UUID id) {
      return Optional.ofNullable(rows.get(id));
    }

    Optional<E> referencedBy(ExternalReference reference) {
      return Optional.ofNullable(references.get(reference)).map(rows::get);
    }

    Page<E> page(Predicate<E> listed, Comparator<E> order, PageRequest request) {
      List<E> sorted = rows.values().stream().filter(listed).sorted(order).toList();
      List<E> items = sorted.stream().skip(request.offset()).limit(request.limit()).toList();
      return new Page<>(items, request, sorted.size());
    }
  }
}
