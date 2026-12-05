package afg.achat.afgApprovAchat.service.perdiem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Calculs du per diem, sans dépendance (entièrement testable).
 *
 * <ul>
 *   <li>nombre de jours = arrivée retour − départ aller + 1 (jours calendaires, pas de demi-journée en V1) ;</li>
 *   <li>montant = nombre de jours × taux journalier, arrondi au centime.</li>
 * </ul>
 * Exemple de l'ordre de mission 093/26 : départ le 25/10, retour le 27/10 → 3 jours ;
 * 3 × 150 000 MGA = 450 000 MGA.
 */
public final class CalculPerDiem {

    /** Délai de soumission conseillé avant le départ, en jours ouvrés (alerte non bloquante). */
    public static final int DELAI_CONSEILLE_JOURS_OUVRES = 3;

    private CalculPerDiem() {
    }

    /** Jours calendaires de mission, bornes comprises ; {@code null} si une date manque ou si elles sont inversées. */
    public static Integer nbJours(LocalDate depart, LocalDate arrivee) {
        if (depart == null || arrivee == null || arrivee.isBefore(depart)) return null;
        return Math.toIntExact(ChronoUnit.DAYS.between(depart, arrivee) + 1);
    }

    /** Nombre de jours × taux journalier, arrondi à deux décimales ; {@code null} si une donnée manque. */
    public static BigDecimal montant(Integer nbJours, BigDecimal tauxJournalier) {
        if (nbJours == null || tauxJournalier == null) return null;
        return tauxJournalier.multiply(BigDecimal.valueOf(nbJours)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Jours ouvrés (lundi à vendredi) strictement après {@code aujourdhui} et strictement avant
     * {@code depart} : le temps laissé aux validations. Zéro si le départ est passé ou imminent.
     * Les jours fériés ne sont pas déduits.
     */
    public static int joursOuvresAvant(LocalDate aujourdhui, LocalDate depart) {
        if (aujourdhui == null || depart == null) return 0;
        int n = 0;
        for (LocalDate j = aujourdhui.plusDays(1); j.isBefore(depart); j = j.plusDays(1)) {
            DayOfWeek d = j.getDayOfWeek();
            if (d != DayOfWeek.SATURDAY && d != DayOfWeek.SUNDAY) n++;
        }
        return n;
    }

    /** Le départ laisse moins que le délai conseillé (alerte non bloquante). */
    public static boolean delaiCourt(LocalDate aujourdhui, LocalDate depart) {
        return depart != null && joursOuvresAvant(aujourdhui, depart) < DELAI_CONSEILLE_JOURS_OUVRES;
    }
}
