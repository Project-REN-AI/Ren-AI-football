// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CatalogApiContractTest {

  private static final String GET = "GET";
  private static final String ONE = "/competitions/{id}";
  private static final String JSON = "application/json";
  private static final String PROBLEM_JSON = "application/problem+json";
  private static final String COMPETITION =
      "{\"id\":\"01900000-0000-7000-8000-000000000001\",\"name\":\"Premier League\","
          + "\"area\":\"England\"}";
  private static final String NOT_FOUND =
      "{\"type\":\"https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"
          + "catalog.competition-not-found.md\",\"title\":\"Competition Not Found\",\"status\":404,"
          + "\"detail\":\"No competition has the id 01900000-0000-7000-8000-000000000001.\","
          + "\"code\":\"catalog.competition-not-found\","
          + "\"traceId\":\"4bf92f3577b34da6a3ce929d0e0e4736\","
          + "\"instance\":\"/competitions/01900000-0000-7000-8000-000000000001\"}";

  @Test
  void acceptsTheDocumentedCompetition() {
    assertThat(CatalogApiContract.violations(GET, ONE, 200, JSON, COMPETITION)).isEmpty();
  }

  @Test
  void acceptsTheDocumentedProblem() {
    assertThat(CatalogApiContract.violations(GET, ONE, 404, PROBLEM_JSON, NOT_FOUND)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"id\":\"01900000-0000-7000-8000-000000000001\",\"name\":\"Premier League\","
            + "\"area\":\"England\",\"externalReference\":\"2021\"}",
        "{\"id\":\"01900000-0000-7000-8000-000000000001\",\"name\":\"Premier League\"}",
        "{\"id\":\"2021\",\"name\":\"Premier League\",\"area\":\"England\"}"
      })
  void rejectsCompetitionTheSchemaDoesNotDescribe(String body) {
    assertThat(CatalogApiContract.violations(GET, ONE, 200, JSON, body)).isNotEmpty();
  }

  @Test
  void rejectsProblemThatBreaksTheProblemSchemaItRefersTo() {
    assertThat(
            CatalogApiContract.violations(
                GET, ONE, 404, PROBLEM_JSON, NOT_FOUND.replace("\"code\":", "\"kode\":")))
        .isNotEmpty();
  }

  @Test
  void rejectsUndocumentedStatus() {
    assertThat(CatalogApiContract.violations(GET, ONE, 409, PROBLEM_JSON, NOT_FOUND))
        .containsExactly("GET /competitions/{id} does not document status 409");
  }

  @Test
  void rejectsUndocumentedMediaType() {
    assertThat(CatalogApiContract.violations(GET, ONE, 200, "text/plain", COMPETITION))
        .containsExactly("GET /competitions/{id} does not document text/plain for status 200");
  }
}
