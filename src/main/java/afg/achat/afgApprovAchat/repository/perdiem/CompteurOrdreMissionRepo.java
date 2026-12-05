package afg.achat.afgApprovAchat.repository.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.CompteurOrdreMission;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CompteurOrdreMissionRepo extends JpaRepository<CompteurOrdreMission, Integer> {

    /** Crée le compteur de l'année s'il n'existe pas (sans erreur si une autre transaction l'a créé). */
    @Modifying
    @Query(value = "INSERT INTO compteur_ordre_mission (annee, dernier_numero) VALUES (:annee, 0) ON CONFLICT (annee) DO NOTHING",
            nativeQuery = true)
    void creerSiAbsent(@Param("annee") int annee);

    /** Compteur de l'année, verrouillé jusqu'à la fin de la transaction (deux validations S.G. simultanées). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CompteurOrdreMission c WHERE c.annee = :annee")
    Optional<CompteurOrdreMission> verrouiller(@Param("annee") int annee);
}
