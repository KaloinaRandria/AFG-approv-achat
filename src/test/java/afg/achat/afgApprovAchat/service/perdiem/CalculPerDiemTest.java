package afg.achat.afgApprovAchat.service.perdiem;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class CalculPerDiemTest {

    @Test
    void ordreDeMission093_26FaitTroisJours() {
        assertEquals(3, CalculPerDiem.nbJours(LocalDate.of(2026, 10, 25), LocalDate.of(2026, 10, 27)));
    }

    @Test
    void allerEtRetourLeMemeJourFontUnJour() {
        LocalDate j = LocalDate.of(2026, 10, 25);
        assertEquals(1, CalculPerDiem.nbJours(j, j));
    }

    @Test
    void datesInverseesOuManquantesNeDonnentPasDeJours() {
        assertNull(CalculPerDiem.nbJours(LocalDate.of(2026, 10, 27), LocalDate.of(2026, 10, 25)));
        assertNull(CalculPerDiem.nbJours(null, LocalDate.of(2026, 10, 25)));
    }

    @Test
    void troisJoursACentCinquanteMilleFontQuatreCentCinquanteMille() {
        assertEquals(new BigDecimal("450000.00"), CalculPerDiem.montant(3, new BigDecimal("150000")));
    }

    @Test
    void tauxEnFrancCfaAlEtranger() {
        // Cadre moyen, Afrique : 60 000 XOF par jour, 5 jours
        assertEquals(new BigDecimal("300000.00"), CalculPerDiem.montant(5, new BigDecimal("60000.00")));
    }

    @Test
    void montantSansTauxEstVide() {
        assertNull(CalculPerDiem.montant(3, null));
        assertNull(CalculPerDiem.montant(null, BigDecimal.TEN));
    }

    @Test
    void joursOuvresExcluentLeWeekEnd() {
        // Jeudi 26/11/2026 → départ lundi 30/11 : seul vendredi 27 est ouvré entre les deux
        assertEquals(1, CalculPerDiem.joursOuvresAvant(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 30)));
        // Lundi 30/11 → départ lundi 07/12 : du mardi au vendredi
        assertEquals(4, CalculPerDiem.joursOuvresAvant(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 7)));
        // Départ passé
        assertEquals(0, CalculPerDiem.joursOuvresAvant(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 1)));
    }

    @Test
    void delaiCourtEnDessousDeTroisJoursOuvres() {
        LocalDate lundi = LocalDate.of(2026, 11, 30);
        assertTrue(CalculPerDiem.delaiCourt(lundi, LocalDate.of(2026, 12, 3)));   // mar, mer : 2
        assertFalse(CalculPerDiem.delaiCourt(lundi, LocalDate.of(2026, 12, 4)));  // mar, mer, jeu : 3
    }
}
