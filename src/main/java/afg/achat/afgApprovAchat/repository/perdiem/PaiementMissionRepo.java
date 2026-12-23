package afg.achat.afgApprovAchat.repository.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.PaiementMission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PaiementMissionRepo extends JpaRepository<PaiementMission, Integer> {

    /** Paiements d'une mission, dans l'ordre de création. */
    @Query("SELECT p FROM PaiementMission p WHERE p.mission.id = :idMission ORDER BY p.dateCreation, p.id")
    List<PaiementMission> deLaMission(@Param("idMission") String idMission);

    /** Paiement en attente de la mission (au plus un, index unique ux_paiement_mission_a_regler). */
    @Query("SELECT p FROM PaiementMission p WHERE p.mission.id = :idMission AND p.statut = 'A_REGLER'")
    Optional<PaiementMission> enAttente(@Param("idMission") String idMission);
}
