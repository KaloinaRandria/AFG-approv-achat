package afg.achat.afgApprovAchat.repository.bonSortie;

import afg.achat.afgApprovAchat.model.bonSortie.BonSortieFille;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BonSortieFilleRepo extends JpaRepository<BonSortieFille, Integer> {
    List<BonSortieFille> findByBonSortieMere(BonSortieMere bonSortieMere);
    List<BonSortieFille> findByDemandeFille(DemandeFille demandeFille);

    // Total sorti pour une DemandeFille (toutes BS confondues, statut CONFIRME)
    @Query("""
        SELECT COALESCE(SUM(f.quantiteSortie), 0)
        FROM BonSortieFille f
        WHERE f.demandeFille = :demandeFille
          AND f.bonSortieMere.statut = 'CONFIRME'
    """)
    double sumQuantiteSortieByDemandeFille(@Param("demandeFille") DemandeFille demandeFille);

    /** Pour chaque ligne de demande : [id de la ligne, quantité sortie sur les bons confirmés]. */
    @Query("""
        SELECT f.demandeFille.id, COALESCE(SUM(f.quantiteSortie), 0)
        FROM BonSortieFille f
        WHERE f.demandeFille IN :lignes
          AND f.bonSortieMere.statut = 'CONFIRME'
        GROUP BY f.demandeFille.id
    """)
    List<Object[]> quantitesSortiesParLigne(@Param("lignes") List<DemandeFille> lignes);

    /** Pour chaque bon : [id du bon, nombre de lignes, montant total]. */
    @Query("""
        SELECT f.bonSortieMere.id, COUNT(f), COALESCE(SUM(f.montantTotal), 0)
        FROM BonSortieFille f
        WHERE f.bonSortieMere IN :bons
        GROUP BY f.bonSortieMere.id
    """)
    List<Object[]> totauxParBon(@Param("bons") List<BonSortieMere> bons);

    /** Lignes de plusieurs bons de sortie (extraction de l'audit). */
    @Query("SELECT l FROM BonSortieFille l WHERE l.bonSortieMere IN :bons ORDER BY l.bonSortieMere.id, l.id")
    List<BonSortieFille> lignesDesBons(@Param("bons") java.util.Collection<BonSortieMere> bons);
}
