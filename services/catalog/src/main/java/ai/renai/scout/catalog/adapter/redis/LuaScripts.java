// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.redis;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Reads each Lua script of this package once, into its text, so that running it never reaches for
 * the resource again, whatever thread or web application loaded the class that runs it.
 */
final class LuaScripts {

  private LuaScripts() {}

  /** Returns the script at {@code path} on the classpath, which answers an integer. */
  static RedisScript<Long> load(String path) {
    try (InputStream script =
        Objects.requireNonNull(
            LuaScripts.class.getResourceAsStream("/" + path), "missing Lua script " + path)) {
      return RedisScript.of(new String(script.readAllBytes(), StandardCharsets.UTF_8), Long.class);
    } catch (IOException e) {
      throw new UncheckedIOException("could not read the Lua script " + path, e);
    }
  }
}
