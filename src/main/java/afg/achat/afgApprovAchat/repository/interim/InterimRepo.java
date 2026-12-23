package afg.achat.afgApprovAchat.repository.interim;

import afg.achat.afgApprovAchat.model.interim.Interim;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface InterimRepo extends JpaRepository<Interim, Integer>, JpaSpecificationExecutor<Interim> {

    List<Interim> findByStatutOrderByDateDebutAscIdAsc(Interim.Statut statut);

    /** Charge l'intérim en le verrouillant : deux décisions simultanées passent l'une après l'autre. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM Interim i WHERE i.id = :id")
    Optional<Interim> verrouiller(@Param("id") int id);

    /** Intérims où la personne est titulaire ou intérimaire, du plus récent au plus ancien. */
    @Query("""
        SELECT i FROM Interim i WHERE i.titulaire.id = :id OR i.interimaire.id = :id
        ORDER BY i.dateDebut DESC, i.id DESC
        """)
    List<Interim> findConcernant(@Param("id") int utilisateurId);

    /** Intérims du titulaire, dans ces statuts, qui ont au moins un jour commun avec la période. */
    @Query("""
        SELECT i FROM Interim i
        WHERE i.titulaire.id = :titulaireId AND i.statut IN :statuts
          AND i.dateDebut <= :fin AND i.dateFin >= :debut
        ORDER BY i.dateDebut
        """)
    List<Interim> findChevauchements(@Param("titulaireId") int titulaireId,
                                     @Param("statuts") Collection<Interim.Statut> statuts,
                                     @Param("debut") LocalDate debut, @Param("fin") LocalDate fin);

    /** Intérims en vigueur ce jour-là, tenus par cette personne ; les deux comptes doivent être actifs. */
    @Query("""
        SELECT i FROM Interim i
        WHERE i.interimaire.id = :interimaireId AND i.statut = :valide
          AND i.dateDebut <= :jour AND i.dateFin >= :jour
          AND i.titulaire.actif = true AND i.interimaire.actif = true
        ORDER BY i.titulaire.nom, i.id
        """)
    List<Interim> findEnVigueurParInterimaire(@Param("interimaireId") int interimaireId,
                                              @Param("jour") LocalDate jour,
                                              @Param("valide") Interim.Statut valide);

    /**
     * Intérims en vigueur ce jour-là, dont le titulaire est sous l'autorité de cette personne et dont
     * l'intérimaire est lui-même un collaborateur direct du titulaire.
     */
    @Query("""
        SELECT i FROM Interim i
        WHERE i.titulaire.superieurHierarchique.id = :superieurId
          AND i.interimaire.superieurHierarchique.id = i.titulaire.id AND i.statut = :valide
          AND i.dateDebut <= :jour AND i.dateFin >= :jour
          AND i.titulaire.actif = true AND i.interimaire.actif = true
        """)
    List<Interim> findTenusParUnCollaborateur(@Param("superieurId") int superieurId,
                                              @Param("jour") LocalDate jour,
                                              @Param("valide") Interim.Statut valide);

    /** Tous les intérims dont la période contient ce jour. */
    @Query("SELECT i FROM Interim i WHERE i.statut = :valide AND i.dateDebut <= :jour AND i.dateFin >= :jour ORDER BY i.id")
    List<Interim> findEnVigueur(@Param("jour") LocalDate jour, @Param("valide") Interim.Statut valide);

    /** Intérim en vigueur ce jour-là pour ce titulaire : un seul au plus (contrainte de la base). */
    @Query("""
        SELECT i FROM Interim i
        WHERE i.titulaire.id = :titulaireId AND i.statut = :valide
          AND i.dateDebut <= :jour AND i.dateFin >= :jour
          AND i.titulaire.actif = true AND i.interimaire.actif = true
        """)
    Optional<Interim> findEnVigueurParTitulaire(@Param("titulaireId") int titulaireId,
                                                @Param("jour") LocalDate jour,
                                                @Param("valide") Interim.Statut valide);
}
