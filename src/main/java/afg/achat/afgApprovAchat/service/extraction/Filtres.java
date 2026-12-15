package afg.achat.afgApprovAchat.service.extraction;

import java.util.ArrayList;
import java.util.List;

/** Filtres appliqués à une extraction, en clair pour le fichier et le journal ; les filtres vides sont omis. */
public class Filtres {

    private final List<String> lignes = new ArrayList<>();

    public Filtres avec(String nom, Object valeur) {
        if (valeur != null && !valeur.toString().isBlank()) lignes.add(nom + " : " + valeur.toString().trim());
        return this;
    }

    /** {@code null} si aucun filtre. */
    public String texte() {
        return lignes.isEmpty() ? null : String.join(" ; ", lignes);
    }
}
