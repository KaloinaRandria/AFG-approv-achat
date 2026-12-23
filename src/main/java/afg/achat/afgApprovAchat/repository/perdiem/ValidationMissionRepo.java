package afg.achat.afgApprovAchat.repository.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ValidationMissionRepo extends JpaRepository<ValidationMission, Integer> {

    /** Historique d'une mission, dans l'ordre chronologique. */
    @Query("SELECT v FROM ValidationMission v WHERE v.mission.id = :idMission ORDER BY v.dateDecision, v.id")
    List<ValidationMission> historique(@Param("idMission") String idMission);
}
