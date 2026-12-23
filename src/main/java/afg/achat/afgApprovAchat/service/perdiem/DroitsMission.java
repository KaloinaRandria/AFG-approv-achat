package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.perdiem.ValidationMissionRepo;
import afg.achat.afgApprovAchat.service.interim.DroitDecision;
import afg.achat.afgApprovAchat.service.interim.DroitDecision.DecisionPassee;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import org.springframework.security.core.Authentication;

import java.util.ArrayList;
import java.util.List;

/**
 * Droit de décider d'une mission à son étape actuelle, en son nom ou par intérim : validations de l'ordre
 * de mission et décompte de retour (DRH). Partagé par {@link MissionWorkflowService} et
 * {@link MissionReglementService}. Les autres actions (saisie, paiement, annulation) ne se transmettent pas.
 */
final class DroitsMission {

    private DroitsMission() {
    }

    static DroitDecision calculer(Mission m, Utilisateur u, Authentication auth,
                                  InterimService interimService, ValidationMissionRepo validationRepo) {
        if (m == null || !m.getStatut().seTransmetParInterim()) return DroitDecision.AUCUN;
        boolean decompte = m.getStatut() == EtapeMission.REGULARISATION_DRH;
        boolean propre = decompte ? MissionReglementService.peutValiderDecompte(m, u, auth)
                : MissionWorkflowService.peutDecider(m, u, auth);
        return DroitDecision.calculer(u, auth, m.roleRequis(), propre,
                () -> interimService.titulairesRemplacesPar(u),
                () -> autresEtapes(m, validationRepo.historique(m.getId())),
                m.getMissionnaire(), decompte ? m.getRegularisePar() : m.getSaisiPar());
    }

    /**
     * Approbations d'un autre rôle depuis la dernière soumission. Le DRH valide la mission puis son
     * décompte : c'est le même rôle, une même personne peut donc tenir les deux.
     */
    static List<DecisionPassee> autresEtapes(Mission m, List<ValidationMission> historique) {
        List<DecisionPassee> decisions = new ArrayList<>();
        for (ValidationMission v : historique) {
            if (v.getDecision() == Decision.SOUMISSION) {
                decisions.clear();
            } else if (v.getDecision() == Decision.APPROBATION
                    && !m.getStatut().getRoleRequis().equals(v.getEtape().getRoleRequis())) {
                decisions.add(new DecisionPassee(v.getActeur(), v.getTitulaire()));
            }
        }
        return decisions;
    }
}
