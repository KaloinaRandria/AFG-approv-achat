package afg.achat.afgApprovAchat.repository.audit;

import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.model.audit.JournalConnexion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

/** Ajout et lecture seulement : le dépôt n'expose volontairement ni modification ni suppression. */
public interface JournalConnexionRepo extends Repository<JournalConnexion, Long> {

    JournalConnexion save(JournalConnexion ligne);

    /** @param texte morceau de l'adresse saisie, du nom ou de l'adresse IP ; vide = tous */
    @Query(value = """
        SELECT j FROM JournalConnexion j LEFT JOIN FETCH j.utilisateur u
        WHERE (:evenement IS NULL OR j.evenement = :evenement)
          AND j.date >= :du AND j.date < :avant
          AND (:texte = '' OR LOWER(CONCAT(COALESCE(j.identifiant, ''), ' ', COALESCE(u.nom, ''), ' ',
                COALESCE(u.prenom, ''), ' ', COALESCE(j.adresseIp, ''))) LIKE LOWER(CONCAT('%', :texte, '%')))
        ORDER BY j.date DESC, j.id DESC
        """,
        countQuery = """
        SELECT COUNT(j) FROM JournalConnexion j LEFT JOIN j.utilisateur u
        WHERE (:evenement IS NULL OR j.evenement = :evenement)
          AND j.date >= :du AND j.date < :avant
          AND (:texte = '' OR LOWER(CONCAT(COALESCE(j.identifiant, ''), ' ', COALESCE(u.nom, ''), ' ',
                COALESCE(u.prenom, ''), ' ', COALESCE(j.adresseIp, ''))) LIKE LOWER(CONCAT('%', :texte, '%')))
        """)
    Page<JournalConnexion> rechercher(@Param("evenement") EvenementConnexion evenement, @Param("texte") String texte,
                                      @Param("du") LocalDateTime du, @Param("avant") LocalDateTime avant, Pageable pageable);
}
