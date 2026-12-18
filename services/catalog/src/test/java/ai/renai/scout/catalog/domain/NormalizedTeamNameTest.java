// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NormalizedTeamNameTest {

  @ParameterizedTest
  @CsvSource({
    "Atlético Madrid, Atletico Madrid",
    "Bodø/Glimt, Bodo Glimt",
    "Łódź, Lodz",
    "Wisła Kraków, Wisla Krakow",
    "Brøndby IF, Brondby IF",
    "Æbelø, Aebelo",
    "Hajduk Đakovo, Hajduk Dakovo",
    "Ħamrun Spartans, Hamrun Spartans",
    "Ŧeam Ŋorth, Team North",
    "Coŀlbató, Collbato",
    "ĸapitan, Kapitan",
    "Borussia Mönchengladbach, Borussia Monchengladbach",
    "Fußball Club, Fussball",
    "Manchester United FC, Manchester United",
    "AFC Bournemouth, Bournemouth"
  })
  void comparesTheSameClubWrittenWithAndWithoutItsDiacriticsAndClubWordsAsEqual(
      String written, String plain) {
    assertThat(NormalizedTeamName.of(written)).isEqualTo(NormalizedTeamName.of(plain));
  }
}
