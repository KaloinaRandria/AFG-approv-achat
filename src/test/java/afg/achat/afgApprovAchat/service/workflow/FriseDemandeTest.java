package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande.DecisionValidation;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.util.TypeDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etape;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat;
import org.junit.jupiter.api.Test;

import java.util.List;

import static afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat.*;
import static org.junit.jupiter.api.Assertions.*;

class FriseDemandeTest {

    private final Utilisateur demandeur = utilisateur(1, "RAKOTO");
    private final Utilisateur n1 = utilisateur(2, "RABE");
    private final Utilisateur mg = utilisateur(3, "RASOA");

    @Test
    void demandeEnAttenteDesMoyensGeneraux() {
        DemandeMere d = demande(StatutDemande.VALIDATION_N1);
        List<Etape> frise = FriseDemande.construire(d, List.of(
                v(StatutDemande.CREE, DecisionValidation.APPROUVE, n1)), false, TypeDemande.AUTRE);

        assertEquals(List.of("Création", "N+1", "Moyens Généraux", "Contrôleur de gestion", "D.F.C.", "S.G."),
                frise.stream().map(Etape::libelle).toList());
        assertEquals(List.of(FAIT, FAIT, EN_COURS, A_VENIR, A_VENIR, A_VENIR), etats(frise));
        assertSame(demandeur, frise.get(0).acteur());
        assertSame(n1, frise.get(1).acteur());
        assertNull(frise.get(2).acteur());
    }

    @Test
    void leValideurDUneEtapeEstSaDerniereApprobation() {
        // Les M.G. modifient une ligne (journal à l'étape N1) puis valident : la validation est la dernière
        DemandeMere d = demande(StatutDemande.VALIDATION_N2);
        Utilisateur autreMg = utilisateur(4, "RANDRIA");
        List<Etape> frise = FriseDemande.construire(d, List.of(
                v(StatutDemande.CREE, DecisionValidation.APPROUVE, n1),
                v(StatutDemande.VALIDATION_N1, DecisionValidation.APPROUVE, autreMg),
                v(StatutDemande.VALIDATION_N1, DecisionValidation.APPROUVE, mg)), false, TypeDemande.AUTRE);

        assertSame(mg, frise.get(2).acteur());
        assertEquals(EN_COURS, frise.get(3).etat());
    }

    @Test
    void demandeRefuseeParLesMoyensGeneraux() {
        DemandeMere d = demande(StatutDemande.REFUSE);
        List<Etape> frise = FriseDemande.construire(d, List.of(
                v(StatutDemande.CREE, DecisionValidation.APPROUVE, n1),
                v(StatutDemande.VALIDATION_N1, DecisionValidation.REFUSE, mg)), false, TypeDemande.AUTRE);

        assertEquals(List.of(FAIT, FAIT, REFUSE, ABANDONNE, ABANDONNE, ABANDONNE), etats(frise));
        assertSame(mg, frise.get(2).acteur());
    }

    @Test
    void circuitRaccourciDuMateriel() {
        DemandeMere d = demande(StatutDemande.VALIDE);
        List<Etape> frise = FriseDemande.construire(d, List.of(), false, TypeDemande.FOURNITURE);

        assertEquals(List.of("Création", "N+1", "Moyens Généraux", "Contrôleur de gestion"),
                frise.stream().map(Etape::libelle).toList());
        assertTrue(frise.stream().allMatch(Etape::estFaite));
    }

    @Test
    void circuitParLeCodep() {
        DemandeMere d = demande(StatutDemande.DECISION_CODEP);
        List<Etape> frise = FriseDemande.construire(d, List.of(), true, TypeDemande.AUTRE);

        assertEquals("Comité de dépense", frise.get(3).libelle());
        assertEquals(EN_COURS, frise.get(3).etat());
    }

    @Test
    void brouillonEnCoursDeCreation() {
        List<Etape> frise = FriseDemande.construire(demande(StatutDemande.BROUILLON), List.of(), false, TypeDemande.AUTRE);

        assertEquals(EN_COURS, frise.get(0).etat());
        assertNull(frise.get(0).acteur());
    }

    @Test
    void demandeAnnuleeApresValidationGardeSonCircuitComplet() {
        List<Etape> frise = FriseDemande.construire(demande(StatutDemande.ANNULEE), List.of(), false, TypeDemande.AUTRE);

        assertTrue(frise.stream().allMatch(Etape::estFaite));
    }

    private static List<Etat> etats(List<Etape> frise) {
        return frise.stream().map(Etape::etat).toList();
    }

    private DemandeMere demande(int statut) {
        DemandeMere d = new DemandeMere();
        d.setStatut(statut);
        d.setDemandeur(demandeur);
        return d;
    }

    private static ValidationDemande v(int etape, DecisionValidation decision, Utilisateur validateur) {
        ValidationDemande v = new ValidationDemande();
        v.setEtape(etape);
        v.setDecision(decision);
        v.setValidateur(validateur);
        return v;
    }

    private static Utilisateur utilisateur(int id, String nom) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom(nom);
        return u;
    }
}
