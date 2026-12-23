package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etape;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat;
import org.junit.jupiter.api.Test;

import java.util.List;

import static afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat.*;
import static org.junit.jupiter.api.Assertions.*;

class FriseMissionTest {

    private final Utilisateur rh = utilisateur(1, "RAKOTO");
    private final Utilisateur drh = utilisateur(2, "RABE");
    private final Utilisateur cg = utilisateur(3, "RASOA");

    @Test
    void missionEnAttenteDuControleDeGestion() {
        Mission m = mission(EtapeMission.VALIDATION_CG);
        List<Etape> frise = FriseMission.construire(m, List.of(
                v(m, EtapeMission.BROUILLON, Decision.SOUMISSION, rh),
                v(m, EtapeMission.VALIDATION_DRH, Decision.APPROBATION, drh)));

        assertEquals(List.of(FAIT, FAIT, EN_COURS, A_VENIR, A_VENIR, A_VENIR, A_VENIR), etats(frise));
        assertSame(rh, frise.get(0).acteur());
        assertSame(drh, frise.get(1).acteur());
        assertNull(frise.get(2).acteur());
    }

    @Test
    void missionRefuseeParLeControleur() {
        Mission m = mission(EtapeMission.REFUSEE);
        List<Etape> frise = FriseMission.construire(m, List.of(
                v(m, EtapeMission.BROUILLON, Decision.SOUMISSION, rh),
                v(m, EtapeMission.VALIDATION_DRH, Decision.APPROBATION, drh),
                v(m, EtapeMission.VALIDATION_CG, Decision.REFUS, cg)));

        assertEquals(List.of(FAIT, FAIT, REFUSE, ABANDONNE, ABANDONNE, ABANDONNE, ABANDONNE), etats(frise));
    }

    @Test
    void missionAnnuleeApresPaiementDeLAvance() {
        Mission m = mission(EtapeMission.ANNULEE);
        List<Etape> frise = FriseMission.construire(m, List.of(
                v(m, EtapeMission.EMISE, Decision.PAIEMENT, cg),
                v(m, EtapeMission.PAYEE, Decision.ANNULATION, rh)));

        assertEquals(List.of(FAIT, FAIT, FAIT, FAIT, FAIT, ANNULEE_ICI, ABANDONNE), etats(frise));
    }

    @Test
    void missionClotureeApresUnDecompteConforme() {
        Mission m = mission(EtapeMission.CLOTUREE);
        List<Etape> frise = FriseMission.construire(m, List.of(
                v(m, EtapeMission.PAYEE, Decision.REGULARISATION, rh)));

        assertTrue(frise.stream().allMatch(Etape::estFaite));
        assertSame(rh, frise.get(6).acteur());   // la clôture date du décompte
    }

    @Test
    void renvoiAuRhRevientALaSaisie() {
        Mission m = mission(EtapeMission.BROUILLON);
        List<Etape> frise = FriseMission.construire(m, List.of(
                v(m, EtapeMission.BROUILLON, Decision.SOUMISSION, rh),
                v(m, EtapeMission.VALIDATION_DRH, Decision.RENVOI, drh)));

        assertEquals(EN_COURS, frise.get(0).etat());
        assertEquals(A_VENIR, frise.get(1).etat());
    }

    private static List<Etat> etats(List<Etape> frise) {
        return frise.stream().map(Etape::etat).toList();
    }

    private static Mission mission(EtapeMission statut) {
        Mission m = new Mission();
        m.setId("MS00000007");
        m.setStatut(statut);
        return m;
    }

    private static ValidationMission v(Mission m, EtapeMission etape, Decision d, Utilisateur acteur) {
        return new ValidationMission(m, etape, d, acteur, null);
    }

    private static Utilisateur utilisateur(int id, String nom) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom(nom);
        return u;
    }
}
