package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.repository.util.RechercheTexte;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class RechercheTexteTest {

    /** Évalue les motifs LIKE comme PostgreSQL le ferait sur un texte déjà normalisé. */
    private static boolean trouve(String saisie, String texteEnBase) {
        String texte = RechercheTexte.sansAccents(texteEnBase.toLowerCase());
        return RechercheTexte.mots(saisie).stream()
                .allMatch(mot -> RechercheTexte.motifsTolerants(mot).stream()
                        .anyMatch(motif -> like(texte, motif)));
    }

    private static boolean like(String texte, String motif) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < motif.length(); i++) {
            char c = motif.charAt(i);
            if (c == '\\') regex.append(Pattern.quote(String.valueOf(motif.charAt(++i))));
            else if (c == '%') regex.append(".*");
            else if (c == '_') regex.append('.');
            else regex.append(Pattern.quote(String.valueOf(c)));
        }
        return Pattern.compile(regex.toString(), Pattern.DOTALL).matcher(texte).matches();
    }

    @Test
    void accentsEtCasseIgnores() {
        assertThat(trouve("electricite", "Facture Électricité janvier")).isTrue();
        assertThat(trouve("ÉLECTRICITÉ", "facture electricite")).isTrue();
    }

    @Test
    void motsDansNimporteQuelOrdre() {
        assertThat(trouve("bureau fournitures", "Fournitures de bureau")).isTrue();
        assertThat(trouve("bureau cartouche", "Fournitures de bureau")).isFalse();
    }

    @Test
    void uneFauteDeFrappeAdmise() {
        String texte = "Achat de fournitures de bureau";
        assertThat(trouve("fournitere", texte)).isTrue();   // lettre fausse
        assertThat(trouve("fournture", texte)).isTrue();    // lettre oubliée
        assertThat(trouve("fourrniture", texte)).isTrue();  // lettre en trop
        assertThat(trouve("forunitures", texte)).isTrue();  // lettres inversées
        assertThat(trouve("fonrnitere", texte)).isFalse();  // deux fautes
    }

    @Test
    void pasDeToleranceSurLesMotsCourts() {
        assertThat(RechercheTexte.motifsTolerants("pc")).containsExactly("%pc%");
        assertThat(trouve("pv", "Achat PC portable")).isFalse();
    }

    @Test
    void jokersSaisisCherchesTelsQuels() {
        Set<String> motifs = RechercheTexte.motifsTolerants("a_b");
        assertThat(motifs).containsExactly("%a\\_b%");
        assertThat(trouve("50%", "remise 50% accordée")).isTrue();
        assertThat(trouve("50%", "remise 500 accordée")).isFalse();
    }
}
