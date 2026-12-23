// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Links the Match of each Ingestion Batch the catalog consumes to the catalog, and keeps the {@link
 * MatchLink} of each batch. The {@link Season} is the one the configuration maps the edition of the
 * match to, among those that no other edition of its Data Provider is linked to; each {@link Team}
 * is the one of that season the reference of the Data Provider is linked to, else the one of that
 * season with the same {@link NormalizedTeamName}, else the one of that season whose name is the
 * target of that name in the {@link TeamAliases}, else the team the reference is linked to; the
 * {@link Match} is the one of that season between those teams on the local date of the match. What
 * has no pair is created with only the reference of the Data Provider of the batch, a team under
 * the name its alias gives or else the name the Data Provider gives, and what is found gets that
 * reference when neither it nor the reference is linked to another. The link never adds to the
 * season a team whose normalized name the season already has, nor lands both sides of the match on
 * one team: two teams of the season are one only when they are the same team, while a team that
 * joins the season is compared by the normalized name it has or would get. With the match it
 * records the squad of each team: each {@link Player} is the one the reference of the Data Provider
 * is linked to, or a new player with that reference; its name, date of birth and nationality are
 * each the ones of the most recent {@link DatedMatch} that brings it and gives them, and each
 * {@link SquadMembership} of the player in that team and season takes the shirt number and the
 * position of the most recent match of the season that brings it and gives them, so that linking
 * the same matches in any order leaves the same catalog, and what a match omits never takes out
 * what the catalog knows. The squad memberships the match brings replace those it brought before,
 * and a link that is neither {@code LINKED} nor {@code CREATED} brings none; a membership that no
 * match brings any more is removed, and its player kept. Linking the same batch again leaves the
 * catalog as it was. It never takes the {@link CatalogLock}, and each change it commits is told,
 * after the commit, as {@link CatalogChanged}. Reading the Raw Records is tried up to three times,
 * and so is committing the link when the {@link CatalogStore} gives it up for a {@link
 * CatalogWriteConflict}, waiting between tries for a backoff that doubles each time.
 */
public final class MatchLinking {

  private static final String SAME_TEAM = "same-team";
  private static final int ENTITIES_PER_READ = 200;
  private static final int READ_ATTEMPTS = 3;
  private static final int COMMIT_ATTEMPTS = 3;
  private static final ZoneOffset WESTERNMOST = ZoneOffset.ofHours(-12);
  private static final ZoneOffset EASTERNMOST = ZoneOffset.ofHours(14);
  private static final Comparator<ExternalReference> PLAYER_LOCK_ORDER =
      Comparator.comparing(ExternalReference::dataProvider).thenComparing(ExternalReference::id);

  private final CatalogStore store;
  private final CatalogSyncStore syncs;
  private final MatchLinkStore links;
  private final RawRecordSource source;
  private final IdGenerator ids;
  private final Clock clock;
  private final CatalogChangedHandler changeHandler;
  private final Map<SourceEdition, MappedSeason> editions;
  private final TeamAliases aliases;
  private final Pause pause;
  private final Duration initialBackoff;

  /**
   * Creates the linking that reads each match from {@code source} into the catalog kept in {@code
   * store}, finds in {@code syncs} the competition of each code that {@code editions} maps an
   * edition to, pairs the teams whose names pair none through {@code aliases}, keeps each link in
   * {@code links}, draws the ids of new entities and links from {@code ids}, dates the links and
   * the names of new teams by {@code clock}, hands each {@link CatalogChanged} to {@code
   * changeHandler} and waits through {@code pause} before trying to read the Raw Records again,
   * first for {@code initialBackoff}.
   */
  public MatchLinking(
      CatalogStore store,
      CatalogSyncStore syncs,
      MatchLinkStore links,
      RawRecordSource source,
      IdGenerator ids,
      Clock clock,
      CatalogChangedHandler changeHandler,
      Map<SourceEdition, MappedSeason> editions,
      TeamAliases aliases,
      Pause pause,
      Duration initialBackoff) {
    this.store = store;
    this.syncs = syncs;
    this.links = links;
    this.source = source;
    this.ids = ids;
    this.clock = clock;
    this.changeHandler = changeHandler;
    this.editions = Map.copyOf(editions);
    this.aliases = aliases;
    this.pause = pause;
    this.initialBackoff = initialBackoff;
  }

  /**
   * Links the match of {@code batch} and returns its {@link MatchLink}, kept together with the
   * changes to the catalog: {@code CREATED} when the match was created, {@code LINKED} when the
   * catalog had it, {@code UNLINKED} with the reason, changing nothing else, when the edition is
   * not mapped, the mapped competition is not in the catalog, two or more seasons, teams or matches
   * could be the one, or, with the code {@code same-team} and the name of the team of the season it
   * would land on, a side would add to the season a team whose normalized name the season already
   * has or both sides would land on one team, and {@code FAILED} with the reason, changing nothing
   * else, when {@code source} cannot describe the match in any of the three tries or the thread is
   * interrupted while it waits to try again, whose interrupt flag it then sets again. An {@code
   * UNLINKED} or {@code FAILED} link removes the squad memberships the match brought.
   *
   * @throws CatalogWriteConflict if the store gave up the link for a concurrent change in each of
   *     the three tries, or the thread is interrupted while it waits to try again, whose interrupt
   *     flag it then sets again; nothing is kept then
   */
  public MatchLink link(IngestionBatchIngested batch) {
    RawMatch raw;
    try {
      raw = read(batch);
    } catch (RawRecordFailure failure) {
      return failed(batch, failure.failure() + ": " + failure.getMessage());
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return failed(
          batch, "interrupted: the linking was interrupted before reading the raw records again");
    }
    Instant now = clock.now();
    List<CatalogChanged> changes = new ArrayList<>();
    MatchLink kept =
        commit(() -> {
          changes.clear();
          Linking linking = new Linking(batch, raw, now, changes);
          try {
            MatchLink resolved = linking.run();
            return keep(
                resolved,
                linking.squad(),
                store.replaceMatchSquads(
                    new DatedMatch(batch.match(), raw.date()), linking.squad()),
                changes);
          } catch (UnlinkedMatch unlinked) {
            return keep(
                unresolved(batch, MatchLinkState.UNLINKED, unlinked.reason(), now),
                List.of(),
                store.removeMatchSquads(batch.match()),
                changes);
          }
        });
    changeHandler.handle(changes);
    return kept;
  }

  private MatchLink commit(Supplier<MatchLink> changes) {
    Duration backoff = initialBackoff;
    for (int attempt = 1; attempt < COMMIT_ATTEMPTS; attempt++) {
      try {
        return store.atomically(changes);
      } catch (CatalogWriteConflict conflict) {
        try {
          pause.pause(backoff);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          CatalogWriteConflict given =
              new CatalogWriteConflict(
                  "the linking was interrupted before committing the link again", interrupted);
          given.addSuppressed(conflict);
          throw given;
        }
        backoff = backoff.multipliedBy(2);
      }
    }
    return store.atomically(changes);
  }

  private MatchLink keep(
      MatchLink link,
      List<SquadMembership> brought,
      List<SquadMembership> takenOut,
      List<CatalogChanged> changes) {
    Set<UUID> described = new LinkedHashSet<>();
    brought.forEach(membership -> described.add(membership.player().id()));
    takenOut.forEach(membership -> described.add(membership.player().id()));
    List<SquadMembership> squads = new ArrayList<>(takenOut);
    for (UUID player : described) {
      changes.add(CatalogChanged.player(player));
      squads.addAll(store.squadMembershipsOf(player));
    }
    for (SquadMembership membership : squads) {
      store
          .season(membership.season())
          .ifPresent(season ->
              changes.add(
                  CatalogChanged.team(membership.team(), season.id(), season.competition())));
    }
    links.save(link);
    return link;
  }

  private RawMatch read(IngestionBatchIngested batch) throws InterruptedException {
    Duration backoff = initialBackoff;
    for (int attempt = 1; attempt < READ_ATTEMPTS; attempt++) {
      try {
        return source.match(batch);
      } catch (RawRecordFailure failure) {
        pause.pause(backoff);
        backoff = backoff.multipliedBy(2);
      }
    }
    return source.match(batch);
  }

  private MatchLink failed(IngestionBatchIngested batch, String reason) {
    MatchLink failed = unresolved(batch, MatchLinkState.FAILED, reason, clock.now());
    List<CatalogChanged> changes = new ArrayList<>();
    commit(() -> {
      changes.clear();
      return keep(failed, List.of(), store.removeMatchSquads(batch.match()), changes);
    });
    changeHandler.handle(changes);
    return failed;
  }

  private MatchLink unresolved(
      IngestionBatchIngested batch, MatchLinkState state, String reason, Instant now) {
    return new MatchLink(ids.next(), batch, state, reason, null, List.of(), List.of(), now);
  }

  private static <T> Optional<T> single(List<T> candidates, Supplier<UnlinkedMatch> ambiguity) {
    return switch (candidates.size()) {
      case 0 -> Optional.empty();
      case 1 -> Optional.of(candidates.getFirst());
      default -> throw ambiguity.get();
    };
  }

  private static List<Team> named(NormalizedTeamName name, List<Team> teams) {
    return teams.stream()
        .filter(team -> NormalizedTeamName.of(team.currentName().name()).equals(name))
        .toList();
  }

  private static <T> List<T> all(Function<PageRequest, Page<T>> read) {
    List<T> items = new ArrayList<>();
    Page<T> page;
    int offset = 0;
    do {
      page = read.apply(new PageRequest(offset, ENTITIES_PER_READ));
      items.addAll(page.items());
      offset += ENTITIES_PER_READ;
    } while (offset < page.total());
    return items;
  }

  private final class Linking {

    private final IngestionBatchIngested batch;
    private final RawMatch raw;
    private final Instant now;
    private final List<CatalogChanged> changes;
    private final List<LinkedEntity> linked = new ArrayList<>();
    private final List<LinkedEntity> created = new ArrayList<>();
    private final List<SquadMembership> brought = new ArrayList<>();
    private final Set<UUID> createdPlayers = new HashSet<>();

    Linking(IngestionBatchIngested batch, RawMatch raw, Instant now, List<CatalogChanged> changes) {
      this.batch = batch;
      this.raw = raw;
      this.now = now;
      this.changes = changes;
    }

    MatchLink run() {
      SourceEdition edition = batch.edition();
      MappedSeason mapped = editions.get(edition);
      if (mapped == null) {
        throw new UnlinkedMatch(
            "edition-not-mapped", "the configuration maps no season to the edition " + edition);
      }
      UUID competition =
          syncs
              .syncedCompetition(mapped.competition())
              .filter(id -> store.competition(id).isPresent())
              .orElseThrow(() ->
                  new UnlinkedMatch(
                      "competition-not-in-catalog",
                      "no Catalog Sync brought the competition " + mapped.competition()));
      ExternalReference seasonReference = edition.seasonReference();
      Optional<Season> season =
          store
              .seasonReferencedBy(seasonReference)
              .or(() -> seasonStartingIn(competition, mapped, seasonReference));
      List<Team> seasonTeams =
          season.map(found -> all(page -> store.teams(found.id(), page))).orElse(List.of());
      Optional<Team> home = team(raw.homeTeam(), seasonTeams);
      Optional<Team> away = team(raw.awayTeam(), seasonTeams);
      refuseTheSameTeam(
          landing(home, raw.homeTeam(), seasonTeams), landing(away, raw.awayTeam(), seasonTeams));
      Optional<Match> match =
          store.matchReferencedBy(batch.match()).or(() -> pairedMatch(season, home, away));

      Season linkedSeason =
          season
              .map(found -> linkSeason(found, seasonReference))
              .orElseGet(() -> createSeason(competition, seasonReference));
      UUID homeTeam = recordTeam(home, raw.homeTeam(), linkedSeason);
      UUID awayTeam = recordTeam(away, raw.awayTeam(), linkedSeason);
      MatchLinkState state =
          match
              .map(found -> {
                linkMatch(found);
                return MatchLinkState.LINKED;
              })
              .orElseGet(() -> {
                createMatch(linkedSeason, homeTeam, awayTeam);
                return MatchLinkState.CREATED;
              });
      Map<ExternalReference, Player> players = recordPlayers();
      recordSquad(raw.homeSquad(), homeTeam, linkedSeason, players);
      recordSquad(raw.awaySquad(), awayTeam, linkedSeason, players);
      LinkedTeams teams =
          new LinkedTeams(
              new EntityReference(homeTeam, raw.homeTeam().reference()),
              new EntityReference(awayTeam, raw.awayTeam().reference()));
      return new MatchLink(ids.next(), batch, state, null, teams, linked, created, now);
    }

    List<SquadMembership> squad() {
      return brought;
    }

    private TeamLanding landing(
        Optional<Team> found, ProvidedTeam provided, List<Team> seasonTeams) {
      Optional<Team> inSeason =
          found.filter(team -> seasonTeams.stream().anyMatch(each -> each.id().equals(team.id())));
      if (inSeason.isPresent()) {
        return new InSeason(provided.name(), inSeason.get());
      }
      String name =
          found.map(team -> team.currentName().name()).orElseGet(() -> newTeamName(provided));
      NormalizedTeamName key = NormalizedTeamName.of(name);
      return new Joining(provided.name(), name, key, named(key, seasonTeams).stream().findFirst());
    }

    private void refuseTheSameTeam(TeamLanding home, TeamLanding away) {
      Optional<String> shared =
          home.seasonTeam()
              .flatMap(homeTeam ->
                  away.seasonTeam().filter(awayTeam -> awayTeam.id().equals(homeTeam.id())))
              .map(team -> team.currentName().name())
              .or(() -> joiningAlike(home, away));
      if (shared.isPresent()) {
        throw new UnlinkedMatch(
            SAME_TEAM,
            home.provided()
                + " and "
                + away.provided()
                + " would both be the team "
                + shared.get()
                + " of the season");
      }
      for (TeamLanding side : List.of(home, away)) {
        if (side instanceof Joining joining && joining.namesake().isPresent()) {
          throw new UnlinkedMatch(
              SAME_TEAM,
              joining.provided()
                  + " would add "
                  + joining.name()
                  + " to the season, which already has the team "
                  + joining.namesake().get().currentName().name());
        }
      }
    }

    private static Optional<String> joiningAlike(TeamLanding home, TeamLanding away) {
      return home instanceof Joining homeJoining
              && away instanceof Joining awayJoining
              && homeJoining.key().equals(awayJoining.key())
          ? Optional.of(homeJoining.name())
          : Optional.empty();
    }

    private Optional<Season> seasonStartingIn(
        UUID competition, MappedSeason mapped, ExternalReference reference) {
      List<Season> starting =
          all(page -> store.seasons(competition, page)).stream()
              .filter(season -> season.startDate().getYear() == mapped.year())
              .filter(season ->
                  store
                      .referenceOf(
                          CatalogChanged.Entity.SEASON, season.id(), reference.dataProvider())
                      .isEmpty())
              .toList();
      return single(
          starting,
          () ->
              new UnlinkedMatch(
                  "ambiguous-season",
                  starting.size()
                      + " seasons of the competition "
                      + mapped.competition()
                      + " start in "
                      + mapped.year()));
    }

    private Optional<Team> team(ProvidedTeam provided, List<Team> seasonTeams) {
      Optional<Team> referenced = store.teamReferencedBy(provided.reference());
      if (referenced.isPresent()
          && seasonTeams.stream().anyMatch(team -> team.id().equals(referenced.get().id()))) {
        return referenced;
      }
      NormalizedTeamName name = NormalizedTeamName.of(provided.name());
      List<Team> named = named(name, seasonTeams);
      Optional<Team> paired =
          single(
              named,
              () ->
                  new UnlinkedMatch(
                      "ambiguous-team",
                      named.size() + " teams of the season are named " + provided.name()));
      if (paired.isEmpty()) {
        paired = aliased(provided, name, seasonTeams);
      }
      return paired.or(() -> referenced);
    }

    private Optional<Team> aliased(
        ProvidedTeam provided, NormalizedTeamName name, List<Team> seasonTeams) {
      return aliases
          .targetOf(name)
          .flatMap(target -> {
            List<Team> named = named(NormalizedTeamName.of(target), seasonTeams);
            return single(
                named,
                () ->
                    new UnlinkedMatch(
                        "ambiguous-team",
                        named.size()
                            + " teams of the season are named "
                            + target
                            + ", the alias of "
                            + provided.name()));
          });
    }

    private Optional<Match> pairedMatch(
        Optional<Season> season, Optional<Team> home, Optional<Team> away) {
      if (season.isEmpty() || home.isEmpty() || away.isEmpty()) {
        return Optional.empty();
      }
      UUID homeTeam = home.get().id();
      UUID awayTeam = away.get().id();
      List<Match> paired =
          all(page -> store.matches(season.get().id(), page)).stream()
              .filter(match -> match.homeTeam().equals(homeTeam))
              .filter(match -> match.awayTeam().equals(awayTeam))
              .filter(this::playedOnTheLocalDate)
              .toList();
      return single(
          paired,
          () ->
              new UnlinkedMatch(
                  "ambiguous-match",
                  paired.size()
                      + " matches of the season between "
                      + raw.homeTeam().name()
                      + " and "
                      + raw.awayTeam().name()
                      + " start on "
                      + raw.date()));
    }

    private boolean playedOnTheLocalDate(Match match) {
      return !raw.date().isBefore(match.startsAt().atOffset(WESTERNMOST).toLocalDate())
          && !raw.date().isAfter(match.startsAt().atOffset(EASTERNMOST).toLocalDate());
    }

    private Season linkSeason(Season season, ExternalReference reference) {
      if (free(
          CatalogChanged.Entity.SEASON,
          season.id(),
          reference,
          store.seasonReferencedBy(reference).map(Season::id))) {
        store.saveSeason(season, reference);
      }
      linked.add(new LinkedEntity(CatalogChanged.Entity.SEASON, season.id()));
      changes.add(CatalogChanged.season(season.id(), season.competition()));
      return season;
    }

    private Season createSeason(UUID competition, ExternalReference reference) {
      Season season = new Season(ids.next(), competition, raw.seasonStart(), raw.seasonEnd());
      store.saveSeason(season, reference);
      created.add(new LinkedEntity(CatalogChanged.Entity.SEASON, season.id()));
      changes.add(CatalogChanged.season(season.id(), competition));
      return season;
    }

    private UUID recordTeam(Optional<Team> found, ProvidedTeam provided, Season season) {
      Team team;
      if (found.isPresent()) {
        team = found.get();
        if (free(
            CatalogChanged.Entity.TEAM,
            team.id(),
            provided.reference(),
            store.teamReferencedBy(provided.reference()).map(Team::id))) {
          store.saveTeam(team, provided.reference());
        }
        linked.add(new LinkedEntity(CatalogChanged.Entity.TEAM, team.id()));
      } else {
        team = Team.named(ids.next(), newTeamName(provided), now);
        store.saveTeam(team, provided.reference());
        created.add(new LinkedEntity(CatalogChanged.Entity.TEAM, team.id()));
      }
      store.addTeamToSeason(season.id(), team.id());
      changes.add(CatalogChanged.team(team.id(), season.id(), season.competition()));
      return team.id();
    }

    private String newTeamName(ProvidedTeam provided) {
      return aliases.targetOf(NormalizedTeamName.of(provided.name())).orElse(provided.name());
    }

    private void linkMatch(Match match) {
      if (free(
          CatalogChanged.Entity.MATCH,
          match.id(),
          batch.match(),
          store.matchReferencedBy(batch.match()).map(Match::id))) {
        store.saveMatch(match, batch.match());
      }
      linked.add(new LinkedEntity(CatalogChanged.Entity.MATCH, match.id()));
      store
          .season(match.season())
          .ifPresent(season ->
              changes.add(CatalogChanged.match(match.id(), season.id(), season.competition())));
    }

    private void createMatch(Season season, UUID homeTeam, UUID awayTeam) {
      Match match =
          new Match(
              ids.next(),
              season.id(),
              homeTeam,
              awayTeam,
              raw.startsAt(),
              MatchStatus.FINISHED,
              null);
      store.saveMatch(match, batch.match());
      created.add(new LinkedEntity(CatalogChanged.Entity.MATCH, match.id()));
      changes.add(CatalogChanged.match(match.id(), season.id(), season.competition()));
    }

    private void recordSquad(
        List<ProvidedSquadMembership> provided,
        UUID team,
        Season season,
        Map<ExternalReference, Player> players) {
      for (ProvidedSquadMembership membership : provided) {
        Player player = Objects.requireNonNull(players.get(membership.player().reference()));
        LinkedEntity entity = new LinkedEntity(CatalogChanged.Entity.PLAYER, player.id());
        if (!linked.contains(entity) && !created.contains(entity)) {
          (createdPlayers.contains(player.id()) ? created : linked).add(entity);
        }
        brought.add(
            new SquadMembership(
                player, team, season.id(), membership.shirtNumber(), membership.position()));
      }
    }

    private Map<ExternalReference, Player> recordPlayers() {
      Map<ExternalReference, ProvidedPlayer> provided = new TreeMap<>(PLAYER_LOCK_ORDER);
      for (ProvidedSquadMembership membership :
          Stream.concat(raw.homeSquad().stream(), raw.awaySquad().stream()).toList()) {
        provided.put(membership.player().reference(), membership.player());
      }
      Map<ExternalReference, Player> players = new HashMap<>();
      provided.forEach((reference, player) -> players.put(reference, recordPlayer(player)));
      return players;
    }

    private Player recordPlayer(ProvidedPlayer provided) {
      Optional<Player> found = store.playerReferencedBy(provided.reference());
      Player described =
          new Player(
              found.map(Player::id).orElseGet(ids::next),
              provided.name(),
              provided.dateOfBirth(),
              provided.nationality());
      if (found.isEmpty()) {
        store.savePlayer(described, provided.reference());
        createdPlayers.add(described.id());
      }
      return described;
    }

    private boolean free(
        CatalogChanged.Entity entity, UUID id, ExternalReference reference, Optional<UUID> holder) {
      return holder.map(id::equals).orElse(true)
          && store
              .referenceOf(entity, id, reference.dataProvider())
              .map(reference::equals)
              .orElse(true);
    }
  }

  private sealed interface TeamLanding permits InSeason, Joining {

    String provided();

    Optional<Team> seasonTeam();
  }

  private record InSeason(String provided, Team team) implements TeamLanding {

    @Override
    public Optional<Team> seasonTeam() {
      return Optional.of(team);
    }
  }

  private record Joining(
      String provided, String name, NormalizedTeamName key, Optional<Team> namesake)
      implements TeamLanding {

    @Override
    public Optional<Team> seasonTeam() {
      return namesake;
    }
  }

  private static final class UnlinkedMatch extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String codeAndDetail;

    UnlinkedMatch(String code, String detail) {
      super(code + ": " + detail);
      this.codeAndDetail = code + ": " + detail;
    }

    String reason() {
      return codeAndDetail;
    }
  }
}
