// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.persistence;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.CatalogWriteConflict;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.DatedMatch;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.PlayerSquadMembership;
import ai.renai.scout.catalog.domain.ReferencedEntity;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SquadMembership;
import ai.renai.scout.catalog.domain.Team;
import ai.renai.scout.catalog.domain.TeamName;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link CatalogStore} over the Postgres database of the catalog, whose tables the Flyway
 * migrations in {@code db/migration} create; it never creates a table itself. Instants keep the
 * microseconds of {@code timestamptz}.
 */
public final class PostgresCatalogStore implements CatalogStore {

  private static final String PLAYERS = "players";
  private static final String NATIONALITY = "nationality";
  private static final String DATE_OF_BIRTH = "dateOfBirth";
  private static final String MOST_RECENT_FIRST =
      " order by b.match_date desc, length(b.match_external_id) desc,"
          + " b.match_external_id collate \"C\" desc limit 1";
  private static final String COMPETITION_TYPE = "competition";
  private static final String SEASON_TYPE = "season";
  private static final String TEAM_TYPE = "team";
  private static final String MATCH_TYPE = "match";
  private static final String PLAYER_TYPE = "player";
  private static final String PLAYER_COLUMNS =
      "select p.id, p.name, p.date_of_birth, p.nationality from players p";
  private static final String SQUAD_COLUMNS =
      "select p.id, p.name, p.date_of_birth, p.nationality, sm.team_id, sm.season_id,"
          + " sm.shirt_number, sm.position from squad_memberships sm"
          + " join players p on p.id = sm.player_id";
  private static final String COMPETITION_COLUMNS =
      "select c.id, c.name, c.area from competitions c";
  private static final String SEASON_COLUMNS =
      "select s.id, s.competition_id, s.start_date, s.end_date from seasons s";
  private static final String MATCH_COLUMNS =
      "select m.id, m.season_id, m.home_team_id, m.away_team_id, m.starts_at, m.status,"
          + " m.regular_time_home, m.regular_time_away, m.extra_time_home, m.extra_time_away,"
          + " m.penalties_home, m.penalties_away from matches m";
  private static final String REFERENCED_BY =
      " join external_references r on r.entity_id = %s.id and r.entity_type = :type"
          + " where r.data_provider = :dataProvider and r.external_id = :externalId";
  private static final String TEAM_NAMES =
      "select n.team_id, n.name, n.since, n.until from team_names n";
  private static final String LIMIT_OFFSET = " limit :limit offset :offset";
  private static final String ID = "id";
  private static final String ENTITY_TYPE = "type";
  private static final String NAME = "name";
  private static final String SEASON_PARAMETER = "season";
  private static final String TEAM_PARAMETER = "team";
  private static final String PLAYER_PARAMETER = "player";
  private static final String MATCH_PARAMETER = "match";
  private static final String TEAM_ID = "team_id";
  private static final String SEASON_ID = "season_id";
  private static final String LIMIT = "limit";
  private static final String OFFSET = "offset";
  private static final String DATA_PROVIDER = "dataProvider";
  private static final String SHIRT_NUMBER = "shirtNumber";
  private static final String POSITION = "position";
  private static final String FOREIGN_KEY_VIOLATION = "23503";
  private static final Comparator<SquadKey> SQUAD_KEY_ORDER =
      Comparator.comparing(SquadKey::team)
          .thenComparing(SquadKey::season)
          .thenComparing(SquadKey::player);

  private final JdbcClient jdbc;
  private final TransactionTemplate writing;
  private final TransactionTemplate reading;

  /** Keeps the catalog in the database {@code dataSource} connects to. */
  public PostgresCatalogStore(DataSource dataSource) {
    DataSourceTransactionManager transactions = new DataSourceTransactionManager(dataSource);
    this.jdbc = JdbcClient.create(dataSource);
    this.writing = new TransactionTemplate(transactions);
    this.reading = new TransactionTemplate(transactions);
    reading.setReadOnly(true);
    reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
  }

  @Override
  public <T> T atomically(Supplier<T> changes) {
    try {
      return Objects.requireNonNull(writing.execute(status -> changes.get()));
    } catch (ConcurrencyFailureException conflict) {
      throw new CatalogWriteConflict(
          "Postgres gave up the transaction for a concurrent one", conflict);
    } catch (DataIntegrityViolationException violation) {
      if (FOREIGN_KEY_VIOLATION.equals(sqlStateOf(violation))) {
        throw new CatalogWriteConflict(
            "a concurrent transaction removed a row this one refers to", violation);
      }
      throw violation;
    }
  }

  @Override
  public <T> T snapshot(Supplier<T> reads) {
    return Objects.requireNonNull(reading.execute(status -> reads.get()));
  }

  private static @Nullable String sqlStateOf(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql) {
        return sql.getSQLState();
      }
    }
    return null;
  }

  @Override
  public void saveCompetition(Competition competition, ExternalReference reference) {
    writing.executeWithoutResult(status -> {
      jdbc.sql(
              "insert into competitions (id, name, area) values (:id, :name, :area)"
                  + " on conflict (id) do update set name = excluded.name, area = excluded.area")
          .param(ID, competition.id())
          .param(NAME, competition.name())
          .param("area", competition.area())
          .update();
      link(COMPETITION_TYPE, competition.id(), reference);
    });
  }

  @Override
  public Optional<Competition> competition(UUID id) {
    return jdbc.sql(COMPETITION_COLUMNS + " where c.id = :id")
        .param(ID, id)
        .query(PostgresCatalogStore::competitionRow)
        .optional();
  }

  @Override
  public Optional<Competition> competitionReferencedBy(ExternalReference reference) {
    return jdbc.sql(COMPETITION_COLUMNS + REFERENCED_BY.formatted("c"))
        .params(referenceKey(COMPETITION_TYPE, reference))
        .query(PostgresCatalogStore::competitionRow)
        .optional();
  }

  @Override
  public Page<Competition> competitions(PageRequest request) {
    return page(
        COMPETITION_COLUMNS + " order by c.name collate \"C\", c.id",
        "select count(*) from competitions",
        Map.of(),
        request,
        PostgresCatalogStore::competitionRow);
  }

  @Override
  public void saveSeason(Season season, ExternalReference reference) {
    writing.executeWithoutResult(status -> {
      jdbc.sql(
              "insert into seasons (id, competition_id, start_date, end_date)"
                  + " values (:id, :competition, :startDate, :endDate) on conflict (id) do update"
                  + " set competition_id = excluded.competition_id,"
                  + " start_date = excluded.start_date, end_date = excluded.end_date")
          .param(ID, season.id())
          .param("competition", season.competition())
          .param("startDate", season.startDate())
          .param("endDate", season.endDate())
          .update();
      link(SEASON_TYPE, season.id(), reference);
    });
  }

  @Override
  public Optional<Season> season(UUID id) {
    return jdbc.sql(SEASON_COLUMNS + " where s.id = :id")
        .param(ID, id)
        .query(PostgresCatalogStore::seasonRow)
        .optional();
  }

  @Override
  public Optional<Season> seasonReferencedBy(ExternalReference reference) {
    return jdbc.sql(SEASON_COLUMNS + REFERENCED_BY.formatted("s"))
        .params(referenceKey(SEASON_TYPE, reference))
        .query(PostgresCatalogStore::seasonRow)
        .optional();
  }

  @Override
  public Page<Season> seasons(UUID competition, PageRequest request) {
    return page(
        SEASON_COLUMNS + " where s.competition_id = :parent order by s.start_date desc, s.id",
        "select count(*) from seasons where competition_id = :parent",
        Map.of("parent", competition),
        request,
        PostgresCatalogStore::seasonRow);
  }

  @Override
  public void saveTeam(Team team, ExternalReference reference) {
    writing.executeWithoutResult(status -> {
      jdbc.sql("insert into teams (id) values (:id) on conflict (id) do nothing")
          .param(ID, team.id())
          .update();
      jdbc.sql("select 1 from teams where id = :id for update")
          .param(ID, team.id())
          .query(Integer.class)
          .single();
      jdbc.sql("delete from team_names where team_id = :id").param(ID, team.id()).update();
      for (TeamName name : team.names()) {
        jdbc.sql(
                "insert into team_names (team_id, name, since, until)"
                    + " values (:id, :name, :since, :until)")
            .param(ID, team.id())
            .param(NAME, name.name())
            .param("since", utc(name.since()))
            .param("until", name.until() == null ? null : utc(name.until()))
            .update();
      }
      link(TEAM_TYPE, team.id(), reference);
    });
  }

  @Override
  public Optional<Team> team(UUID id) {
    return teamsWithIds(List.of(id)).stream().findFirst();
  }

  @Override
  public Optional<Team> teamReferencedBy(ExternalReference reference) {
    return jdbc.sql("select t.id from teams t" + REFERENCED_BY.formatted("t"))
        .params(referenceKey(TEAM_TYPE, reference))
        .query(UUID.class)
        .optional()
        .flatMap(this::team);
  }

  @Override
  public void addTeamToSeason(UUID season, UUID team) {
    jdbc.sql(
            "insert into season_teams (season_id, team_id) values (:season, :team)"
                + " on conflict do nothing")
        .param(SEASON_PARAMETER, season)
        .param(TEAM_PARAMETER, team)
        .update();
  }

  @Override
  public Page<Team> teams(UUID season, PageRequest request) {
    return Objects.requireNonNull(
        reading.execute(status -> {
          List<UUID> page =
              jdbc.sql(
                      "select st.team_id from season_teams st join team_names n"
                          + " on n.team_id = st.team_id and n.until is null"
                          + " where st.season_id = :season"
                          + " order by n.name collate \"C\", st.team_id"
                          + LIMIT_OFFSET)
                  .param(SEASON_PARAMETER, season)
                  .param(LIMIT, request.limit())
                  .param(OFFSET, request.offset())
                  .query((row, number) -> row.getObject(TEAM_ID, UUID.class))
                  .list();
          long total =
              jdbc.sql("select count(*) from season_teams where season_id = :season")
                  .param(SEASON_PARAMETER, season)
                  .query(Long.class)
                  .single();
          return new Page<>(teamsWithIds(page), request, total);
        }));
  }

  private List<Team> teamsWithIds(List<UUID> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    Map<UUID, List<TeamName>> names = new LinkedHashMap<>();
    ids.forEach(id -> names.put(id, new ArrayList<>()));
    jdbc.sql(TEAM_NAMES + " where n.team_id in (:ids) order by n.since")
        .param("ids", ids)
        .query(PostgresCatalogStore::namedTeamRow)
        .list()
        .forEach(named ->
            names.computeIfAbsent(named.team(), team -> new ArrayList<>()).add(named.name()));
    return names.entrySet().stream()
        .filter(entry -> !entry.getValue().isEmpty())
        .map(entry -> new Team(entry.getKey(), entry.getValue()))
        .toList();
  }

  @Override
  public List<Season> seasonsOf(UUID team) {
    return jdbc.sql(
            SEASON_COLUMNS
                + " join season_teams st on st.season_id = s.id where st.team_id = :team"
                + " order by s.start_date desc, s.id")
        .param(TEAM_PARAMETER, team)
        .query(PostgresCatalogStore::seasonRow)
        .list();
  }

  @Override
  public void savePlayer(Player player, ExternalReference reference) {
    writing.executeWithoutResult(status -> {
      jdbc.sql(
              "insert into players (id, name, date_of_birth, nationality)"
                  + " values (:id, :name, :dateOfBirth, :nationality) on conflict (id) do update"
                  + " set name = excluded.name, date_of_birth = excluded.date_of_birth,"
                  + " nationality = excluded.nationality")
          .param(ID, player.id())
          .param(NAME, player.name())
          .param(DATE_OF_BIRTH, player.dateOfBirth())
          .param(NATIONALITY, player.nationality())
          .update();
      link(PLAYER_TYPE, player.id(), reference);
    });
  }

  @Override
  public Optional<Player> player(UUID id) {
    return jdbc.sql(PLAYER_COLUMNS + " where p.id = :id")
        .param(ID, id)
        .query(PostgresCatalogStore::playerRow)
        .optional();
  }

  @Override
  public Optional<Player> playerReferencedBy(ExternalReference reference) {
    return jdbc.sql(PLAYER_COLUMNS + REFERENCED_BY.formatted("p"))
        .params(referenceKey(PLAYER_TYPE, reference))
        .query(PostgresCatalogStore::playerRow)
        .optional();
  }

  @Override
  public void saveSquadMembership(SquadMembership membership) {
    jdbc.sql(
            "insert into squad_memberships"
                + " (player_id, team_id, season_id, shirt_number, position)"
                + " values (:player, :team, :season, :shirtNumber, :position)"
                + " on conflict (team_id, season_id, player_id) do update"
                + " set shirt_number = excluded.shirt_number, position = excluded.position")
        .param(PLAYER_PARAMETER, membership.player().id())
        .param(TEAM_PARAMETER, membership.team())
        .param(SEASON_PARAMETER, membership.season())
        .param(SHIRT_NUMBER, membership.shirtNumber())
        .param(POSITION, membership.position())
        .update();
  }

  @Override
  public List<SquadMembership> replaceMatchSquads(DatedMatch match, List<SquadMembership> squad) {
    return replace(match.reference(), match.date(), squad);
  }

  @Override
  public List<SquadMembership> removeMatchSquads(ExternalReference match) {
    return replace(match, null, List.of());
  }

  private List<SquadMembership> replace(
      ExternalReference match, @Nullable LocalDate date, List<SquadMembership> squad) {
    return Objects.requireNonNull(
        writing.execute(status -> {
          SortedSet<UUID> lockedPlayers = new TreeSet<>(playersBroughtBy(match));
          squad.forEach(membership -> lockedPlayers.add(membership.player().id()));
          lockPlayers(lockedPlayers);
          lockTransactionally(
              "squad_membership_matches " + match.dataProvider() + " " + match.id());
          List<SquadKey> before =
              jdbc.sql(
                      "select team_id, season_id, player_id from squad_membership_matches"
                          + " where data_provider = :dataProvider and match_external_id = :match")
                  .param(DATA_PROVIDER, match.dataProvider())
                  .param(MATCH_PARAMETER, match.id())
                  .query(PostgresCatalogStore::squadKeyRow)
                  .list();
          Map<SquadKey, SquadMembership> brought = new TreeMap<>(SQUAD_KEY_ORDER);
          for (SquadMembership membership : squad) {
            brought.put(keyOf(membership), membership);
          }
          SortedSet<SquadKey> touched = new TreeSet<>(SQUAD_KEY_ORDER);
          touched.addAll(before);
          touched.addAll(brought.keySet());
          SortedSet<UUID> players = new TreeSet<>();
          touched.forEach(key -> players.add(key.player()));
          SortedSet<UUID> unlockedPlayers = new TreeSet<>(players);
          unlockedPlayers.removeAll(lockedPlayers);
          lockPlayers(unlockedPlayers);
          lockSquadKeys(touched);
          lockSquadMemberships(
              "(team_id, season_id, player_id) in (select * from unnest(cast(:teams as uuid[]),"
                  + " cast(:seasons as uuid[]), cast(:players as uuid[])))",
              squadKeys(touched));
          jdbc.sql(
                  "delete from squad_membership_matches"
                      + " where data_provider = :dataProvider and match_external_id = :match")
              .param(DATA_PROVIDER, match.dataProvider())
              .param(MATCH_PARAMETER, match.id())
              .update();
          for (SquadMembership membership : brought.values()) {
            jdbc.sql(
                    "insert into squad_memberships"
                        + " (player_id, team_id, season_id, shirt_number, position)"
                        + " values (:player, :team, :season, :shirtNumber, :position)"
                        + " on conflict (team_id, season_id, player_id) do nothing")
                .params(squadKey(membership.team(), membership.season(), membership.player().id()))
                .param(SHIRT_NUMBER, membership.shirtNumber())
                .param(POSITION, membership.position())
                .update();
            jdbc.sql(
                    "insert into squad_membership_matches (team_id, season_id, player_id,"
                        + " data_provider, match_external_id, match_date, shirt_number, position,"
                        + " player_name, player_date_of_birth, player_nationality)"
                        + " values (:team, :season, :player, :dataProvider, :match, :date,"
                        + " :shirtNumber, :position, :name, :dateOfBirth, :nationality)")
                .params(squadKey(membership.team(), membership.season(), membership.player().id()))
                .param(DATA_PROVIDER, match.dataProvider())
                .param(MATCH_PARAMETER, match.id())
                .param("date", Objects.requireNonNull(date))
                .param(SHIRT_NUMBER, membership.shirtNumber())
                .param(POSITION, membership.position())
                .param(NAME, membership.player().name())
                .param(DATE_OF_BIRTH, membership.player().dateOfBirth())
                .param(NATIONALITY, membership.player().nationality())
                .update();
          }
          jdbc.sql(
                  "update players p set name = coalesce("
                      + mostRecentOfPlayer("player_name")
                      + ", p.name), date_of_birth = coalesce("
                      + mostRecentOfPlayer("player_date_of_birth")
                      + ", p.date_of_birth), nationality = coalesce("
                      + mostRecentOfPlayer("player_nationality")
                      + ", p.nationality) where p.id = any(cast(:players as uuid[]))")
              .param(PLAYERS, players.toArray(UUID[]::new))
              .update();
          List<SquadKey> takenOut = new ArrayList<>();
          List<SquadMembership> left = new ArrayList<>();
          for (SquadKey key : touched) {
            if (brought.containsKey(key)) {
              continue;
            }
            takenOut.add(key);
            jdbc.sql(
                    "with removed as (delete from squad_memberships sm"
                        + " where sm.team_id = :team and sm.season_id = :season"
                        + " and sm.player_id = :player and not exists (select 1"
                        + " from squad_membership_matches b where b.team_id = sm.team_id"
                        + " and b.season_id = sm.season_id and b.player_id = sm.player_id)"
                        + " returning sm.*)"
                        + " select p.id, p.name, p.date_of_birth, p.nationality, sm.team_id,"
                        + " sm.season_id, sm.shirt_number, sm.position from removed sm"
                        + " join players p on p.id = sm.player_id")
                .params(squadKey(key.team(), key.season(), key.player()))
                .query(PostgresCatalogStore::squadMembershipRow)
                .optional()
                .ifPresent(left::add);
          }
          jdbc.sql(
                  "update squad_memberships sm set shirt_number = coalesce("
                      + mostRecent("shirt_number")
                      + ", sm.shirt_number), position = coalesce("
                      + mostRecent(POSITION)
                      + ", sm.position) where (sm.team_id, sm.season_id, sm.player_id) in"
                      + " (select * from unnest(cast(:teams as uuid[]), cast(:seasons as uuid[]),"
                      + " cast(:players as uuid[])))")
              .params(squadKeys(touched))
              .update();
          for (SquadKey key : takenOut) {
            jdbc.sql(
                    SQUAD_COLUMNS
                        + " where sm.team_id = :team and sm.season_id = :season"
                        + " and sm.player_id = :player")
                .params(squadKey(key.team(), key.season(), key.player()))
                .query(PostgresCatalogStore::squadMembershipRow)
                .optional()
                .ifPresent(left::add);
          }
          return left;
        }));
  }

  private List<UUID> playersBroughtBy(ExternalReference match) {
    return jdbc.sql(
            "select distinct player_id from squad_membership_matches"
                + " where data_provider = :dataProvider and match_external_id = :match")
        .param(DATA_PROVIDER, match.dataProvider())
        .param(MATCH_PARAMETER, match.id())
        .query((row, number) -> row.getObject("player_id", UUID.class))
        .list();
  }

  private void lockPlayers(SortedSet<UUID> players) {
    jdbc.sql(
            "select 1 from players where id = any(cast(:players as uuid[])) order by id for update")
        .param(PLAYERS, players.toArray(UUID[]::new))
        .query(Integer.class)
        .list();
  }

  private static String mostRecentOfPlayer(String column) {
    return "(select b."
        + column
        + " from squad_membership_matches b where b.player_id = p.id and b."
        + column
        + " is not null"
        + MOST_RECENT_FIRST
        + ")";
  }

  private static String mostRecent(String column) {
    return "(select b."
        + column
        + " from squad_membership_matches b where b.team_id = sm.team_id"
        + " and b.season_id = sm.season_id and b.player_id = sm.player_id and b."
        + column
        + " is not null"
        + MOST_RECENT_FIRST
        + ")";
  }

  private static Map<String, Object> squadKeys(SortedSet<SquadKey> keys) {
    return Map.of(
        "teams",
        keys.stream().map(SquadKey::team).toArray(UUID[]::new),
        "seasons",
        keys.stream().map(SquadKey::season).toArray(UUID[]::new),
        PLAYERS,
        keys.stream().map(SquadKey::player).toArray(UUID[]::new));
  }

  private void lockSquadKeys(SortedSet<SquadKey> keys) {
    for (SquadKey key : keys) {
      lockTransactionally(
          "squad_memberships " + key.team() + " " + key.season() + " " + key.player());
    }
  }

  private void lockSquadMemberships(String rows, Map<String, ?> params) {
    jdbc.sql(
            "select 1 from squad_memberships where "
                + rows
                + " order by team_id, season_id, player_id for update")
        .params(params)
        .query(Integer.class)
        .list();
  }

  private void lockTransactionally(String name) {
    jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:lock, 0))")
        .param("lock", name)
        .query(Object.class)
        .list();
  }

  private static Map<String, Object> squadKey(UUID team, UUID season, UUID player) {
    return Map.of(TEAM_PARAMETER, team, SEASON_PARAMETER, season, PLAYER_PARAMETER, player);
  }

  private static SquadKey squadKeyRow(ResultSet row, int number) throws SQLException {
    return new SquadKey(
        row.getObject(TEAM_ID, UUID.class),
        row.getObject(SEASON_ID, UUID.class),
        row.getObject("player_id", UUID.class));
  }

  private static SquadKey keyOf(SquadMembership membership) {
    return new SquadKey(membership.team(), membership.season(), membership.player().id());
  }

  private record SquadKey(UUID team, UUID season, UUID player) {}

  @Override
  public Page<SquadMembership> squad(UUID team, UUID season, PageRequest request) {
    return page(
        SQUAD_COLUMNS
            + " where sm.team_id = :team and sm.season_id = :season"
            + " order by p.name collate \"C\", p.id",
        "select count(*) from squad_memberships where team_id = :team and season_id = :season",
        Map.of(TEAM_PARAMETER, team, SEASON_PARAMETER, season),
        request,
        PostgresCatalogStore::squadMembershipRow);
  }

  @Override
  public Page<PlayerSquadMembership> playerSquads(UUID player, PageRequest request) {
    return page(
        "select sm.team_id, n.name, s.id, s.competition_id, s.start_date, s.end_date,"
            + " sm.shirt_number, sm.position from squad_memberships sm"
            + " join seasons s on s.id = sm.season_id"
            + " join team_names n on n.team_id = sm.team_id and n.until is null"
            + " where sm.player_id = :player"
            + " order by s.start_date desc, n.name collate \"C\", sm.team_id, s.id",
        "select count(*) from squad_memberships where player_id = :player",
        Map.of(PLAYER_PARAMETER, player),
        request,
        PostgresCatalogStore::playerSquadMembershipRow);
  }

  @Override
  public void saveMatch(Match match, ExternalReference reference) {
    writing.executeWithoutResult(status -> {
      jdbc.sql(
              "insert into matches (id, season_id, home_team_id, away_team_id,"
                  + " starts_at, status, regular_time_home, regular_time_away, extra_time_home,"
                  + " extra_time_away, penalties_home, penalties_away)"
                  + " values (:id, :season, :homeTeam, :awayTeam, :startsAt, :status,"
                  + " :regularHome, :regularAway, :extraHome, :extraAway,"
                  + " :penaltiesHome, :penaltiesAway) on conflict (id) do update"
                  + " set season_id = excluded.season_id,"
                  + " home_team_id = excluded.home_team_id,"
                  + " away_team_id = excluded.away_team_id,"
                  + " starts_at = excluded.starts_at, status = excluded.status,"
                  + " regular_time_home = excluded.regular_time_home,"
                  + " regular_time_away = excluded.regular_time_away,"
                  + " extra_time_home = excluded.extra_time_home,"
                  + " extra_time_away = excluded.extra_time_away,"
                  + " penalties_home = excluded.penalties_home,"
                  + " penalties_away = excluded.penalties_away")
          .param(ID, match.id())
          .param(SEASON_PARAMETER, match.season())
          .param("homeTeam", match.homeTeam())
          .param("awayTeam", match.awayTeam())
          .param("startsAt", utc(match.startsAt()))
          .param("status", match.status().name())
          .params(resultParams(match.result()))
          .update();
      link(MATCH_TYPE, match.id(), reference);
    });
  }

  private static Map<String, @Nullable Integer> resultParams(@Nullable MatchResult result) {
    Map<String, @Nullable Integer> params = new HashMap<>();
    putGoals(params, "regular", result == null ? null : result.regularTime());
    putGoals(params, "extra", result == null ? null : result.extraTime());
    putGoals(params, "penalties", result == null ? null : result.penalties());
    return params;
  }

  private static void putGoals(
      Map<String, @Nullable Integer> params, String part, MatchResult.@Nullable Goals goals) {
    params.put(part + "Home", goals == null ? null : goals.home());
    params.put(part + "Away", goals == null ? null : goals.away());
  }

  @Override
  public Optional<Match> match(UUID id) {
    return jdbc.sql(MATCH_COLUMNS + " where m.id = :id")
        .param(ID, id)
        .query(PostgresCatalogStore::matchRow)
        .optional();
  }

  @Override
  public Optional<Match> matchReferencedBy(ExternalReference reference) {
    return jdbc.sql(MATCH_COLUMNS + REFERENCED_BY.formatted("m"))
        .params(referenceKey(MATCH_TYPE, reference))
        .query(PostgresCatalogStore::matchRow)
        .optional();
  }

  @Override
  public Page<Match> matches(UUID season, PageRequest request) {
    return page(
        MATCH_COLUMNS + " where m.season_id = :parent order by m.starts_at, m.id",
        "select count(*) from matches where season_id = :parent",
        Map.of("parent", season),
        request,
        PostgresCatalogStore::matchRow);
  }

  @Override
  public Optional<ExternalReference> referenceOf(Entity entity, UUID id, String dataProvider) {
    return jdbc.sql(
            "select external_id from external_references where entity_type = :type"
                + " and entity_id = :id and data_provider = :dataProvider")
        .param(ENTITY_TYPE, type(entity))
        .param(ID, id)
        .param(DATA_PROVIDER, dataProvider)
        .query(String.class)
        .optional()
        .map(externalId -> new ExternalReference(dataProvider, externalId));
  }

  @Override
  public List<ReferencedEntity> referencedIn(String dataProvider) {
    return jdbc.sql(
            "select r.entity_type, r.entity_id, exists (select 1 from external_references o"
                + " where o.entity_type = r.entity_type and o.entity_id = r.entity_id"
                + " and o.data_provider <> r.data_provider) as shared"
                + " from external_references r where r.data_provider = :dataProvider"
                + " order by r.entity_type, r.entity_id")
        .param(DATA_PROVIDER, dataProvider)
        .query((row, number) ->
            new ReferencedEntity(
                Entity.valueOf(row.getString("entity_type").toUpperCase(Locale.ROOT)),
                row.getObject("entity_id", UUID.class),
                row.getBoolean("shared")))
        .list();
  }

  @Override
  public boolean delete(Entity entity, UUID id) {
    return Boolean.TRUE.equals(
        writing.execute(status -> {
          jdbc.sql("select 1 from " + table(entity) + " where id = :id for update")
              .param(ID, id)
              .query(Integer.class)
              .list();
          if (inUse(entity, id)) {
            return false;
          }
          squadColumnOf(entity)
              .ifPresent(column -> lockSquadMemberships(column + " = :id", Map.of(ID, id)));
          for (String dependent : dependentsOf(entity)) {
            jdbc.sql("delete from " + dependent).param(ID, id).update();
          }
          jdbc.sql("delete from external_references where entity_type = :type and entity_id = :id")
              .param(ENTITY_TYPE, type(entity))
              .param(ID, id)
              .update();
          return jdbc.sql("delete from " + table(entity) + " where id = :id").param(ID, id).update()
              > 0;
        }));
  }

  private boolean inUse(Entity entity, UUID id) {
    return switch (entity) {
      case COMPETITION -> exists("seasons where competition_id = :id", id);
      case SEASON -> exists("matches where season_id = :id", id);
      case TEAM -> exists("matches where home_team_id = :id or away_team_id = :id", id);
      case MATCH, PLAYER -> false;
    };
  }

  private boolean exists(String rows, UUID id) {
    return jdbc.sql("select exists (select 1 from " + rows + ")")
        .param(ID, id)
        .query(Boolean.class)
        .single();
  }

  private static List<String> dependentsOf(Entity entity) {
    return switch (entity) {
      case SEASON ->
          List.of(
              "squad_membership_matches where season_id = :id",
              "squad_memberships where season_id = :id",
              "season_teams where season_id = :id");
      case TEAM ->
          List.of(
              "squad_membership_matches where team_id = :id",
              "squad_memberships where team_id = :id",
              "season_teams where team_id = :id",
              "team_names where team_id = :id");
      case PLAYER ->
          List.of(
              "squad_membership_matches where player_id = :id",
              "squad_memberships where player_id = :id");
      case COMPETITION, MATCH -> List.of();
    };
  }

  private static Optional<String> squadColumnOf(Entity entity) {
    return switch (entity) {
      case SEASON -> Optional.of(SEASON_ID);
      case TEAM -> Optional.of(TEAM_ID);
      case PLAYER -> Optional.of("player_id");
      case COMPETITION, MATCH -> Optional.empty();
    };
  }

  private static String table(Entity entity) {
    return switch (entity) {
      case COMPETITION -> "competitions";
      case SEASON -> "seasons";
      case MATCH -> "matches";
      case TEAM -> "teams";
      case PLAYER -> PLAYERS;
    };
  }

  private static String type(Entity entity) {
    return entity.name().toLowerCase(Locale.ROOT);
  }

  @Override
  public void unlink(Entity entity, UUID id, String dataProvider) {
    jdbc.sql(
            "delete from external_references where entity_type = :type and entity_id = :id"
                + " and data_provider = :dataProvider")
        .param(ENTITY_TYPE, type(entity))
        .param(ID, id)
        .param(DATA_PROVIDER, dataProvider)
        .update();
  }

  @Override
  public List<SquadMembership> squadMembershipsOf(UUID player) {
    return jdbc.sql(
            SQUAD_COLUMNS + " where sm.player_id = :player order by sm.team_id, sm.season_id")
        .param(PLAYER_PARAMETER, player)
        .query(PostgresCatalogStore::squadMembershipRow)
        .list();
  }

  private <E> Page<E> page(
      String listing, String count, Map<String, ?> params, PageRequest request, RowMapper<E> row) {
    return Objects.requireNonNull(
        reading.execute(status -> {
          List<E> items =
              jdbc.sql(listing + LIMIT_OFFSET)
                  .params(params)
                  .param(LIMIT, request.limit())
                  .param(OFFSET, request.offset())
                  .query(row)
                  .list();
          long total = jdbc.sql(count).params(params).query(Long.class).single();
          return new Page<>(items, request, total);
        }));
  }

  private void link(String type, UUID entity, ExternalReference reference) {
    int inserted =
        jdbc.sql(
                "insert into external_references"
                    + " (entity_type, data_provider, external_id, entity_id)"
                    + " values (:type, :dataProvider, :externalId, :entityId) on conflict do nothing")
            .params(referenceKey(type, reference))
            .param("entityId", entity)
            .update();
    if (inserted == 0 && !referencedEntity(type, reference).equals(Optional.of(entity))) {
      throw new IllegalStateException(
          type
              + " "
              + entity
              + " cannot be linked to "
              + reference
              + ": the reference or the data provider is already linked");
    }
  }

  private Optional<UUID> referencedEntity(String type, ExternalReference reference) {
    return jdbc.sql(
            "select entity_id from external_references where entity_type = :type"
                + " and data_provider = :dataProvider and external_id = :externalId")
        .params(referenceKey(type, reference))
        .query(UUID.class)
        .optional();
  }

  private static Map<String, Object> referenceKey(String type, ExternalReference reference) {
    return Map.of(
        ENTITY_TYPE, type, "dataProvider", reference.dataProvider(), "externalId", reference.id());
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }

  private static NamedTeam namedTeamRow(ResultSet row, int number) throws SQLException {
    OffsetDateTime until = row.getObject("until", OffsetDateTime.class);
    return new NamedTeam(
        row.getObject(TEAM_ID, UUID.class),
        new TeamName(
            row.getString(NAME),
            row.getObject("since", OffsetDateTime.class).toInstant(),
            until == null ? null : until.toInstant()));
  }

  private record NamedTeam(UUID team, TeamName name) {}

  private static Competition competitionRow(ResultSet row, int number) throws SQLException {
    return new Competition(
        row.getObject(ID, UUID.class), row.getString(NAME), row.getString("area"));
  }

  private static Season seasonRow(ResultSet row, int number) throws SQLException {
    return new Season(
        row.getObject(ID, UUID.class),
        row.getObject("competition_id", UUID.class),
        row.getObject("start_date", LocalDate.class),
        row.getObject("end_date", LocalDate.class));
  }

  private static Player playerRow(ResultSet row, int number) throws SQLException {
    return new Player(
        row.getObject(ID, UUID.class),
        row.getString(NAME),
        row.getObject("date_of_birth", LocalDate.class),
        row.getString(NATIONALITY));
  }

  private static SquadMembership squadMembershipRow(ResultSet row, int number) throws SQLException {
    return new SquadMembership(
        playerRow(row, number),
        row.getObject(TEAM_ID, UUID.class),
        row.getObject(SEASON_ID, UUID.class),
        row.getObject("shirt_number", Integer.class),
        row.getString("position"));
  }

  private static PlayerSquadMembership playerSquadMembershipRow(ResultSet row, int number)
      throws SQLException {
    return new PlayerSquadMembership(
        row.getObject(TEAM_ID, UUID.class),
        row.getString(NAME),
        seasonRow(row, number),
        row.getObject("shirt_number", Integer.class),
        row.getString("position"));
  }

  private static Match matchRow(ResultSet row, int number) throws SQLException {
    MatchResult.Goals regularTime = goals(row, "regular_time");
    return new Match(
        row.getObject(ID, UUID.class),
        row.getObject(SEASON_ID, UUID.class),
        row.getObject("home_team_id", UUID.class),
        row.getObject("away_team_id", UUID.class),
        row.getObject("starts_at", OffsetDateTime.class).toInstant(),
        MatchStatus.valueOf(row.getString("status")),
        regularTime == null
            ? null
            : new MatchResult(regularTime, goals(row, "extra_time"), goals(row, "penalties")));
  }

  private static MatchResult.@Nullable Goals goals(ResultSet row, String part) throws SQLException {
    Integer home = row.getObject(part + "_home", Integer.class);
    Integer away = row.getObject(part + "_away", Integer.class);
    return home == null || away == null ? null : new MatchResult.Goals(home, away);
  }
}
