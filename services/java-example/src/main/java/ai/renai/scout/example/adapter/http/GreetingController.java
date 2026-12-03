// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.adapter.http;

import ai.renai.scout.example.domain.Greeting;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Serves {@code GET /greetings?name=} with the domain {@link Greeting}. */
@RestController
public class GreetingController {

  /** Returns the greeting to {@code name}. */
  @GetMapping("/greetings")
  public GreetingResponse greet(@RequestParam String name) {
    return new GreetingResponse(Greeting.to(name).text());
  }

  /** Body of a successful greeting. */
  public record GreetingResponse(String message) {}
}
