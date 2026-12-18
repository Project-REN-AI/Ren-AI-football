// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The name of a {@link Team} as the Match Link compares it: in lower case, without accents nor
 * punctuation, with letters such as {@code ø}, {@code ł} and {@code æ} written in plain Latin, and
 * without the words of club suffixes and prefixes such as {@code FC}, so that {@code Manchester
 * United FC} and {@code Manchester United} compare equal.
 */
public record NormalizedTeamName(String value) {

  private static final Map<String, String> UNDECOMPOSABLE_LETTERS =
      Map.ofEntries(
          Map.entry("ø", "o"),
          Map.entry("ł", "l"),
          Map.entry("ŀ", "l"),
          Map.entry("æ", "ae"),
          Map.entry("œ", "oe"),
          Map.entry("đ", "d"),
          Map.entry("ð", "d"),
          Map.entry("þ", "th"),
          Map.entry("ß", "ss"),
          Map.entry("ı", "i"),
          Map.entry("ħ", "h"),
          Map.entry("ŧ", "t"),
          Map.entry("ĸ", "k"),
          Map.entry("ŋ", "n"));
  private static final Set<String> CLUB_WORDS =
      Set.of("fc", "cf", "afc", "sc", "ac", "cd", "ssc", "sv", "fk", "sk", "bk", "club");

  /** Returns the normalized form of {@code name}. */
  public static NormalizedTeamName of(String name) {
    String folded =
        Normalizer.normalize(name, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT);
    for (Map.Entry<String, String> letter : UNDECOMPOSABLE_LETTERS.entrySet()) {
      folded = folded.replace(letter.getKey(), letter.getValue());
    }
    String plain = folded.replaceAll("[^a-z0-9]+", " ").strip();
    String withoutClubWords =
        Arrays.stream(plain.split(" ", -1))
            .filter(word -> !CLUB_WORDS.contains(word))
            .collect(Collectors.joining(" "));
    return new NormalizedTeamName(withoutClubWords.isEmpty() ? plain : withoutClubWords);
  }
}
