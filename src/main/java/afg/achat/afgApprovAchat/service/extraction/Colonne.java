package afg.achat.afgApprovAchat.service.extraction;

import java.util.function.Function;

/** Colonne d'une feuille Excel : titre et valeur tirée de chaque élément (texte, nombre, date, booléen ou null). */
public record Colonne<T>(String titre, Function<T, Object> valeur) {
}
