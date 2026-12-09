// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class GreetingHttpTest {

  @LocalServerPort private int port;

  @Test
  void greetsTheNameGivenInTheQuery() throws IOException, InterruptedException {
    HttpResponse<String> response = get("/greetings?name=%20Ren%20Football%20");

    assertThat(response)
        .returns(200, HttpResponse::statusCode)
        .returns(Optional.of("application/json"), r -> r.headers().firstValue("Content-Type"))
        .returns("{\"message\":\"Hello, Ren Football!\"}", HttpResponse::body);
  }

  @Test
  void missingNameIsRejectedAsBadRequestRatherThanInternalError()
      throws IOException, InterruptedException {
    assertThat(get("/greetings").statusCode()).isEqualTo(400);
  }

  private HttpResponse<String> get(String pathAndQuery) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpRequest request =
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery)).build();
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
