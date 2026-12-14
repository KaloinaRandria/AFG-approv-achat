package afg.achat.afgApprovAchat.service.bonCommande;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.EtapeValidation;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.StatutBonCommande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etape;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat.*;
import static org.junit.jupiter.api.Assertions.*;

class FriseBonCommandeTest {

    private final Utilisateur createur = utilisateur(1, "RAKOTO");
    private final Utilisateur mg = utilisateur(2, "RABE");

    @Test
    void bonEnAttenteDuSg() {
        BonCommandeMere bc = bon(StatutBonCommande.EN_ATTENTE_VALIDATION);
        bc.setEtapeValidation(EtapeValidation.SG);
        bc.setDateSoumission(LocalDateTime.now());
        bc.setValideMgPar(mg);

        List<Etape> frise = FriseBonCommande.construire(bc);

        assertEquals(List.of(FAIT, FAIT, FAIT, EN_COURS), etats(frise));
        assertSame(createur, frise.get(1).acteur());   // soumis par le créateur à défaut de soumisPar
        assertSame(mg, frise.get(2).acteur());
    }

    @Test
    void bonRejeteRevientALaSoumission() {
        BonCommandeMere bc = bon(StatutBonCommande.BROUILLON);
        bc.setDateSoumission(LocalDateTime.now());   // ancienne soumission, conservée après le rejet
        bc.setValideMgPar(mg);
        bc.setRejetePar(utilisateur(3, "RASOA"));

        assertEquals(List.of(FAIT, EN_COURS, A_VENIR, A_VENIR), etats(FriseBonCommande.construire(bc)));
    }

    @Test
    void bonAnnuleAvantSoumission() {
        assertEquals(List.of(FAIT, ANNULEE_ICI, ABANDONNE, ABANDONNE),
                etats(FriseBonCommande.construire(bon(StatutBonCommande.ANNULE))));
    }

    @Test
    void bonValide() {
        assertTrue(FriseBonCommande.construire(bon(StatutBonCommande.VALIDE)).stream().allMatch(Etape::estFaite));
    }

    private static List<Etat> etats(List<Etape> frise) {
        return frise.stream().map(Etape::etat).toList();
    }

    private BonCommandeMere bon(StatutBonCommande statut) {
        BonCommandeMere bc = new BonCommandeMere();
        bc.setStatut(statut);
        bc.setCreateur(createur);
        return bc;
    }

    private static Utilisateur utilisateur(int id, String nom) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom(nom);
        return u;
    }
}
