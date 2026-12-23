package afg.achat.afgApprovAchat.repository.util;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Recherche texte « indulgente » pour les filtres des listes (Specifications JPA, PostgreSQL).
 *
 * <ul>
 *   <li>sans tenir compte de la casse ni des accents : « electricite » trouve « Électricité » ;</li>
 *   <li>chaque mot saisi doit se trouver dans le texte, dans n'importe quel ordre ;</li>
 *   <li>en mode tolérant, une faute de frappe par mot d'au moins {@value #LONGUEUR_MIN_TOLERANCE}
 *       lettres est admise : une lettre fausse, oubliée, en trop ou deux lettres inversées
 *       (« fournitre », « fourniture », « fouurniture », « forunitures »).</li>
 * </ul>
 *
 * <p>Les accents sont retirés en base avec {@code translate()} : l'extension {@code unaccent}
 * n'est pas installée. La tolérance est faite par des {@code LIKE} générés (pas de {@code pg_trgm}).</p>
 */
public final class RechercheTexte {

    /** En dessous, une faute admise ramènerait trop de résultats sans rapport. */
    public static final int LONGUEUR_MIN_TOLERANCE = 5;

    // Lettres accentuées (minuscules, après LOWER) et leur équivalent sans accent, caractère pour caractère
    private static final String ACCENTUES     = "àáâãäåçèéêëìíîïñòóôõöùúûüýÿœæ";
    private static final String NON_ACCENTUES = "aaaaaaceeeeiiiinooooouuuuyyoa";

    private static final char ECHAPPEMENT = '\\';

    /** Une lettre quelconque (« _ » du LIKE) ; null pour ne pas la confondre avec un « _ » saisi. */
    private static final String JOKER = null;

    private RechercheTexte() {}

    /** Texte de la colonne en minuscules, sans accents, les valeurs nulles vues comme vides. */
    public static Expression<String> normaliserSql(CriteriaBuilder cb, Expression<String> colonne) {
        return sansAccentsSql(cb, cb.lower(cb.coalesce(colonne, "")));
    }

    /** Retire les accents en base avec translate() (l'extension unaccent n'est pas installée). */
    public static Expression<String> sansAccentsSql(CriteriaBuilder cb, Expression<String> texte) {
        return cb.function("translate", String.class, texte, cb.literal(ACCENTUES), cb.literal(NON_ACCENTUES));
    }

    /** Même correspondance que {@link #sansAccentsSql} pour le texte saisi. */
    public static String sansAccents(String texte) {
        StringBuilder sb = new StringBuilder(texte.length());
        for (char c : texte.toCharArray()) {
            int i = ACCENTUES.indexOf(c);
            sb.append(i >= 0 ? NON_ACCENTUES.charAt(i) : c);
        }
        return sb.toString();
    }

    /** Mots saisis, en minuscules et sans accents. */
    public static List<String> mots(String saisie) {
        if (saisie == null) return List.of();
        return Arrays.stream(sansAccents(saisie.trim().toLowerCase()).split("\\s+"))
                .filter(m -> !m.isBlank())
                .toList();
    }

    /** Les caractères joker du LIKE saisis par l'utilisateur sont cherchés tels quels. */
    public static String echapperLike(String mot) {
        return mot.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /**
     * Chaque mot de la saisie doit apparaître dans la colonne, sans tenir compte de la casse ni
     * des accents, avec une faute de frappe admise par mot assez long. {@code null} si la saisie
     * est vide (aucun critère).
     */
    public static Predicate contientTolerant(CriteriaBuilder cb, Expression<String> colonne, String saisie) {
        List<String> mots = mots(saisie);
        if (mots.isEmpty()) return null;
        Expression<String> texte = normaliserSql(cb, colonne);
        List<Predicate> parMot = new ArrayList<>();
        for (String mot : mots) {
            Predicate[] variantes = motifsTolerants(mot).stream()
                    .map(motif -> cb.like(texte, motif, ECHAPPEMENT))
                    .toArray(Predicate[]::new);
            parMot.add(variantes.length == 1 ? variantes[0] : cb.or(variantes));
        }
        return cb.and(parMot.toArray(Predicate[]::new));
    }

    /**
     * Motifs LIKE ({@code %…%}, caractère d'échappement {@code \}) qui trouvent le mot tel quel
     * et, s'il compte au moins {@value #LONGUEUR_MIN_TOLERANCE} lettres, le mot avec une faute :
     * une lettre remplacée, oubliée, en trop, ou deux lettres voisines inversées.
     */
    public static Set<String> motifsTolerants(String mot) {
        Set<String> motifs = new LinkedHashSet<>();
        List<String> lettres = new ArrayList<>(Arrays.asList(mot.split("")));
        motifs.add(motif(lettres));
        int n = mot.length();
        if (n < LONGUEUR_MIN_TOLERANCE) return motifs;

        for (int i = 0; i < n; i++) {
            // Lettre fausse : n'importe quelle lettre à cette place
            List<String> substitution = new ArrayList<>(lettres);
            substitution.set(i, JOKER);
            motifs.add(motif(substitution));

            // Lettre en trop dans la saisie : le texte ne l'a pas
            List<String> enTrop = new ArrayList<>(lettres);
            enTrop.remove(i);
            motifs.add(motif(enTrop));

            // Lettres voisines inversées
            if (i < n - 1 && !lettres.get(i).equals(lettres.get(i + 1))) {
                List<String> inversion = new ArrayList<>(lettres);
                inversion.set(i, lettres.get(i + 1));
                inversion.set(i + 1, lettres.get(i));
                motifs.add(motif(inversion));
            }
        }
        // Lettre oubliée dans la saisie : le texte en a une de plus (à l'intérieur du mot ;
        // aux extrémités, le « % » du LIKE suffit déjà)
        for (int i = 1; i < n; i++) {
            List<String> oubli = new ArrayList<>(lettres);
            oubli.add(i, JOKER);
            motifs.add(motif(oubli));
        }
        return motifs;
    }

    /** Assemble les lettres en motif LIKE : {@link #JOKER} devient « _ », le reste est échappé. */
    private static String motif(List<String> lettres) {
        StringBuilder sb = new StringBuilder("%");
        for (String l : lettres) {
            sb.append(l == JOKER ? "_" : echapperLike(l));
        }
        return sb.append('%').toString();
    }
}
