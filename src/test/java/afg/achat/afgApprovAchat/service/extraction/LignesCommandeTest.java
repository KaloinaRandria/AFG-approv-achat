package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeFille;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Lignes des bons de commande dans l'extraction Excel. */
class LignesCommandeTest {

    @Test
    void leMontantTtcTientCompteDeLaRemiseEtDeLaTvaDuBon() {
        BonCommandeMere bon = new BonCommandeMere();
        bon.setRemise(15);
        bon.setTauxTVA(20);

        assertEquals(1_020_000, montantTtc(bon, 1_000_000), 0.001);
        assertEquals(0, montantTtc(bon, 0), 0.001);
    }

    private static double montantTtc(BonCommandeMere bon, double montantHt) {
        BonCommandeFille ligne = new BonCommandeFille();
        ligne.setBonCommandeMere(bon);
        ligne.setMontantHT(montantHt);
        return (double) Colonnes.LIGNES_COMMANDE.stream()
                .filter(c -> c.titre().equals("Montant TTC")).findFirst().orElseThrow()
                .valeur().apply(ligne);
    }
}
