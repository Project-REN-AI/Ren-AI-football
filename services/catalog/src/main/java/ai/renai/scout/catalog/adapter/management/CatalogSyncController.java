// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import ai.renai.scout.catalog.adapter.http.CanonicalUuidEditor;
import ai.renai.scout.catalog.adapter.sync.CatalogSyncLauncher;
import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CatalogSyncRunner;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.SyncTrigger;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code POST /sync}, {@code GET /sync/{id}} and {@code GET /sync/latest} on the management
 * port only, as {@code contracts/catalog/openapi.yaml} describes them.
 */
@RestController
@RequestMapping("/sync")
public class CatalogSyncController {

  private final CatalogSyncRunner runner;
  private final CatalogSyncLauncher launcher;

  /**
   * Creates the controller that starts syncs with {@code runner} and runs them on {@code launcher}.
   */
  public CatalogSyncController(CatalogSyncRunner runner, CatalogSyncLauncher launcher) {
    this.runner = runner;
    this.launcher = launcher;
  }

  @InitBinder
  void bindCanonicalUuids(WebDataBinder binder) {
    CanonicalUuidEditor.registerOn(binder);
  }

  /**
   * Starts a manual sync of {@code competition} or, without it, of every configured competition,
   * and answers {@code 202} with its id before it runs.
   */
  @PostMapping
  public ResponseEntity<StartedResponse> start(
      @RequestParam Optional<@Size(min = 1) String> competition) {
    CatalogSync started = runner.start(SyncTrigger.MANUAL, competition);
    launcher.launch(started);
    return ResponseEntity.accepted()
        .location(URI.create("/sync/" + started.id()))
        .body(new StartedResponse(started.id()));
  }

  /** Returns the sync that started last. */
  @GetMapping("/latest")
  public SyncResponse latest() {
    return SyncResponse.of(runner.latest());
  }

  /** Returns the sync with {@code id}. */
  @GetMapping("/{id}")
  public SyncResponse sync(@PathVariable UUID id) {
    return SyncResponse.of(runner.sync(id));
  }

  /** Body of a started sync: its id. */
  public record StartedResponse(UUID id) {}

  /**
   * Body of a sync: its id, trigger, start, end once it has finished, and the outcome of each
   * competition already done.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SyncResponse(
      UUID id,
      SyncTrigger trigger,
      Instant startedAt,
      @Nullable Instant finishedAt,
      List<OutcomeResponse> outcomes) {

    static SyncResponse of(CatalogSync sync) {
      return new SyncResponse(
          sync.id(),
          sync.trigger(),
          sync.startedAt(),
          sync.finishedAt(),
          sync.outcomes().stream().map(OutcomeResponse::of).toList());
    }
  }

  /** Body of the outcome of one competition: its code, status and, if it failed, the failure. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record OutcomeResponse(
      String competition, CompetitionOutcome.Status status, @Nullable String failure) {

    static OutcomeResponse of(CompetitionOutcome outcome) {
      return new OutcomeResponse(outcome.competition(), outcome.status(), outcome.failure());
    }
  }
}
