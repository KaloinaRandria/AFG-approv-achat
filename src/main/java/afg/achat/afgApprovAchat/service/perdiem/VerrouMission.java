package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Une action à la fois par mission (validation, paiement, décompte, annulation, brouillon), comme
 * pour les demandes d'achat ({@code WorkflowService.verrouiller}) : de deux actions simultanées, la
 * seconde attend la première et voit le statut qu'elle a laissé.
 */
@Component
@RequiredArgsConstructor
public class VerrouMission {

    private final MissionRepo missionRepo;
    private final EntityManager entityManager;

    /**
     * Verrouille la mission jusqu'à la fin de la transaction, puis la relit. À appeler au début de
     * l'action, avant tout contrôle et toute modification (la relecture écrase l'objet).
     *
     * @param etapeVue étape affichée à l'utilisateur quand il a agi ; l'action est refusée si la mission
     *                 n'y est plus. Sans ce contrôle, un ADMIN (ou un valideur de deux étapes) déciderait
     *                 d'une étape qu'il n'a pas vue. {@code null} : pas de contrôle.
     * @throws IllegalArgumentException mission introuvable, ou déjà traitée par quelqu'un d'autre
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Mission verrouiller(String id, EtapeMission etapeVue) {
        Mission m = missionRepo.verrouiller(id).flatMap(missionRepo::findById)
                .orElseThrow(() -> new IllegalArgumentException("Mission introuvable."));
        entityManager.refresh(m);
        if (etapeVue != null && etapeVue != m.getStatut()) {
            throw new IllegalArgumentException("Cette mission a déjà été traitée entre-temps ("
                    + m.getStatut().getLibelle() + "). Vérifiez son état avant d'agir.");
        }
        return m;
    }
}
