// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GreetingSteps {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @LocalServerPort private int port;

  private @Nullable HttpResponse<String> response;

  @When("a client asks for a greeting to {string}")
  void clientAsksForGreetingTo(String name) throws IOException, InterruptedException {
    String query = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpRequest request =
          HttpRequest.newBuilder(
                  URI.create("http://localhost:" + port + "/greetings?name=" + query))
              .build();
      response = client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  @Then("the service answers with the greeting {string}")
  void theServiceAnswersWithTheGreeting(String message) {
    HttpResponse<String> answer = answer();
    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(body(answer).path("message").asString()).isEqualTo(message);
  }

  @Then("the service answers with the Problem {string} and status {int}")
  void theServiceAnswersWithTheProblem(String code, int status) {
    HttpResponse<String> answer = answer();
    assertThat(answer.statusCode()).isEqualTo(status);
    assertThat(answer.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    assertThat(body(answer).path("code").asString()).isEqualTo(code);
  }

  private HttpResponse<String> answer() {
    return Objects.requireNonNull(response, "no request was sent");
  }

  private static JsonNode body(HttpResponse<String> answer) {
    return JSON.readTree(answer.body());
  }
}
