package afg.achat.afgApprovAchat.repository.audit;

import afg.achat.afgApprovAchat.model.audit.DomaineAudit;
import afg.achat.afgApprovAchat.model.audit.PisteAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

/** Piste d'audit, en lecture seule. */
public interface PisteAuditRepo extends Repository<PisteAudit, String> {

    /** @param texte morceau de la référence, de l'action ou du détail ; vide = tous */
    @Query("""
        SELECT p FROM PisteAudit p
        WHERE (:domaine IS NULL OR p.domaine = :domaine)
          AND p.date >= :du AND p.date < :avant
          AND (:auteur = '' OR LOWER(p.auteur) LIKE LOWER(CONCAT('%', :auteur, '%')))
          AND (:texte = '' OR LOWER(CONCAT(COALESCE(p.reference, ''), ' ', p.action, ' ', COALESCE(p.detail, '')))
                LIKE LOWER(CONCAT('%', :texte, '%')))
        ORDER BY p.date DESC, p.id DESC
        """)
    Page<PisteAudit> rechercher(@Param("domaine") DomaineAudit domaine, @Param("auteur") String auteur,
                                @Param("texte") String texte, @Param("du") LocalDateTime du,
                                @Param("avant") LocalDateTime avant, Pageable pageable);
}
