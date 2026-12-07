package afg.achat.afgApprovAchat.repository.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

@Repository
public interface MissionRepo extends JpaRepository<Mission, Integer> {

    /** Plus grand numéro d'ordre de mission attribué dans l'année, 0 s'il n'y en a pas. */
    @Query("SELECT COALESCE(MAX(m.sequenceOm), 0) FROM Mission m WHERE m.anneeOm = :annee")
    int plusGrandeSequenceOm(@Param("annee") int annee);

    /**
     * Missions du missionnaire, autres que celle donnée ({@code null} pour une création), dont la
     * période [départ aller ; arrivée retour] recoupe [debut ; fin], hors statuts exclus.
     */
    @Query("""
            SELECT m FROM Mission m
            WHERE m.missionnaire.id = :idMissionnaire
              AND (:idExclu IS NULL OR m.id <> :idExclu)
              AND m.statut NOT IN :statutsExclus
              AND m.dateDepartAller <= :fin AND m.dateArriveeRetour >= :debut
            ORDER BY m.dateDepartAller
            """)
    List<Mission> findChevauchements(@Param("idMissionnaire") int idMissionnaire,
                                     @Param("idExclu") Integer idExclu,
                                     @Param("debut") LocalDate debut,
                                     @Param("fin") LocalDate fin,
                                     @Param("statutsExclus") Collection<EtapeMission> statutsExclus);

    /** Missions aux statuts donnés, les plus anciennes soumissions d'abord (liste « à traiter »). */
    @Query("SELECT m FROM Mission m WHERE m.statut IN :statuts ORDER BY m.dateSoumission, m.id")
    List<Mission> findByStatuts(@Param("statuts") Collection<EtapeMission> statuts);

    /** Missions dont l'utilisateur est le missionnaire ou l'auteur de la saisie, les plus récentes d'abord. */
    @Query(value = """
            SELECT m FROM Mission m
            WHERE (m.missionnaire.id = :idUtilisateur OR m.saisiPar.id = :idUtilisateur)
              AND (:statut IS NULL OR m.statut = :statut)
            ORDER BY m.dateDepartAller DESC, m.id DESC
            """,
            countQuery = """
            SELECT COUNT(m) FROM Mission m
            WHERE (m.missionnaire.id = :idUtilisateur OR m.saisiPar.id = :idUtilisateur)
              AND (:statut IS NULL OR m.statut = :statut)
            """)
    Page<Mission> findDe(@Param("idUtilisateur") int idUtilisateur,
                         @Param("statut") EtapeMission statut,
                         Pageable pageable);

    /** Toutes les missions (consultation RH), hors brouillons des autres, les plus récentes d'abord. */
    @Query(value = """
            SELECT m FROM Mission m
            WHERE (m.statut <> 'BROUILLON' OR m.missionnaire.id = :idUtilisateur OR m.saisiPar.id = :idUtilisateur)
              AND (:statut IS NULL OR m.statut = :statut)
            ORDER BY m.dateDepartAller DESC, m.id DESC
            """,
            countQuery = """
            SELECT COUNT(m) FROM Mission m
            WHERE (m.statut <> 'BROUILLON' OR m.missionnaire.id = :idUtilisateur OR m.saisiPar.id = :idUtilisateur)
              AND (:statut IS NULL OR m.statut = :statut)
            """)
    Page<Mission> findToutes(@Param("idUtilisateur") int idUtilisateur,
                             @Param("statut") EtapeMission statut,
                             Pageable pageable);
}
