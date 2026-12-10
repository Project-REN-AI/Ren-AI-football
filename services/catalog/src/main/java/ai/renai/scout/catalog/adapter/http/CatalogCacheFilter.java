// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.CatalogCache;
import ai.renai.scout.catalog.domain.CatalogCache.Hit;
import ai.renai.scout.catalog.domain.CatalogCache.Lookup;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.filter.ServerHttpObservationFilter;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Serves each {@code GET} of the public API by cache-aside: a body kept in the {@link CatalogCache}
 * is answered as it is, as JSON, and a body the controller answers {@code 200} is kept with the
 * template of its route, which a hit gives back to the observation of the request. The key is the
 * path with its parameters sorted by name, and its {@link Owner} is the entity the path names
 * first, such as the season of {@code /seasons/{id}/matches}, or the listing of every competition
 * for {@code /competitions}. A path whose id is not a canonical UUID, or a request with a parameter
 * no route declares, is not cached.
 */
@Component
public class CatalogCacheFilter extends OncePerRequestFilter {

  private static final Map<String, Entity> OWNERS =
      Map.of(
          "competitions", Entity.COMPETITION,
          "seasons", Entity.SEASON,
          "matches", Entity.MATCH,
          "teams", Entity.TEAM,
          "players", Entity.PLAYER);
  private static final String LISTING_OF_COMPETITIONS = "competitions";
  private static final int ID_SEGMENT = 1;
  private static final String ROUTE_END = "\n";
  private static final Set<String> ROUTE_PARAMETERS = Set.of("offset", "limit", "season");

  private final CatalogCache cache;

  /** Creates the filter that keeps the bodies in {@code cache}. */
  public CatalogCacheFilter(CatalogCache cache) {
    this.cache = cache;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !HttpMethod.GET.matches(request.getMethod())
        || !ROUTE_PARAMETERS.containsAll(request.getParameterMap().keySet())
        || owner(request).isEmpty();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Lookup lookup = cache.lookup(owner(request).orElseThrow(), key(request));
    switch (lookup) {
      case Hit hit -> answer(request, response, hit.value());
      case Miss miss -> answerAndKeep(request, response, chain, miss);
    }
  }

  private static void answer(HttpServletRequest request, HttpServletResponse response, String kept)
      throws IOException {
    int end = kept.indexOf(ROUTE_END);
    String route = kept.substring(0, end);
    ServerHttpObservationFilter.findObservationContext(request)
        .ifPresent(context -> context.setPathPattern(route));
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.getOutputStream().write(kept.substring(end + 1).getBytes(StandardCharsets.UTF_8));
  }

  private void answerAndKeep(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain, Miss miss)
      throws ServletException, IOException {
    ContentCachingResponseWrapper answered = new ContentCachingResponseWrapper(response);
    try {
      chain.doFilter(request, answered);
      Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
      if (answered.getStatus() == HttpStatus.OK.value() && route != null) {
        cache.fill(
            miss,
            route.toString()
                + ROUTE_END
                + new String(answered.getContentAsByteArray(), StandardCharsets.UTF_8));
      }
    } finally {
      answered.copyBodyToResponse();
    }
  }

  private static Optional<Owner> owner(HttpServletRequest request) {
    String[] segments = request.getServletPath().replaceFirst("^/", "").split("/", -1);
    Entity entity = OWNERS.get(segments[0]);
    if (entity == null) {
      return Optional.empty();
    }
    if (segments.length > ID_SEGMENT) {
      return canonicalUuid(segments[ID_SEGMENT]).map(id -> Owner.of(entity, id));
    }
    return LISTING_OF_COMPETITIONS.equals(segments[0])
        ? Optional.of(Owner.competitions())
        : Optional.empty();
  }

  private static Optional<UUID> canonicalUuid(String segment) {
    try {
      UUID id = UUID.fromString(segment);
      return id.toString().equals(segment) ? Optional.of(id) : Optional.empty();
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }

  private static String key(HttpServletRequest request) {
    Map<String, String[]> parameters = new TreeMap<>(request.getParameterMap());
    if (parameters.isEmpty()) {
      return request.getServletPath();
    }
    return request.getServletPath()
        + "?"
        + parameters.entrySet().stream()
            .flatMap(parameter ->
                Arrays.stream(parameter.getValue())
                    .map(value -> encode(parameter.getKey()) + "=" + encode(value)))
            .collect(Collectors.joining("&"));
  }

  private static String encode(String part) {
    return URLEncoder.encode(part, StandardCharsets.UTF_8);
  }
}
