package afg.achat.afgApprovAchat.repository.bonCommande;

import afg.achat.afgApprovAchat.model.bonCommande.CompteurBonCommande;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CompteurBonCommandeRepo extends JpaRepository<CompteurBonCommande, Integer> {

    /** Crée le compteur de l'année s'il n'existe pas (sans erreur si une autre transaction l'a créé). */
    @Modifying
    @Query(value = "INSERT INTO compteur_bc (annee, dernier_numero) VALUES (:annee, 0) ON CONFLICT (annee) DO NOTHING",
            nativeQuery = true)
    void creerSiAbsent(@Param("annee") int annee);

    /** Compteur de l'année, verrouillé jusqu'à la fin de la transaction (création d'un bon au même moment). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CompteurBonCommande c WHERE c.annee = :annee")
    Optional<CompteurBonCommande> verrouiller(@Param("annee") int annee);

    /**
     * Plus grand numéro n des bons de l'année (JJMMAAAA-n), 0 s'il n'y en a pas. Un numéro saisi à la
     * main dans un autre format est ignoré.
     */
    @Query(value = """
            SELECT COALESCE(MAX(CAST(SUBSTRING(numero FROM '[0-9]+$') AS INTEGER)), 0)
            FROM bon_commande_mere
            WHERE numero ~ CONCAT('^[0-9]{4}', CAST(:annee AS TEXT), '-[0-9]{1,6}$')
            """, nativeQuery = true)
    int plusGrandNumeroUtilise(@Param("annee") int annee);
}
