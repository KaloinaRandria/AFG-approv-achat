package afg.achat.afgApprovAchat.repository.audit;

import afg.achat.afgApprovAchat.model.audit.JournalExtraction;
import afg.achat.afgApprovAchat.model.audit.TypeExtraction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Ajout et lecture seulement : le dépôt n'expose volontairement ni modification ni suppression. */
public interface JournalExtractionRepo extends Repository<JournalExtraction, Long> {

    JournalExtraction save(JournalExtraction ligne);

    @Query(value = """
        SELECT j FROM JournalExtraction j JOIN FETCH j.utilisateur u
        WHERE (:type IS NULL OR j.type = :type)
          AND (:auteur = '' OR LOWER(CONCAT(COALESCE(u.nom, ''), ' ', COALESCE(u.prenom, ''))) LIKE LOWER(CONCAT('%', :auteur, '%')))
        ORDER BY j.dateExtraction DESC, j.id DESC
        """,
        countQuery = """
        SELECT COUNT(j) FROM JournalExtraction j JOIN j.utilisateur u
        WHERE (:type IS NULL OR j.type = :type)
          AND (:auteur = '' OR LOWER(CONCAT(COALESCE(u.nom, ''), ' ', COALESCE(u.prenom, ''))) LIKE LOWER(CONCAT('%', :auteur, '%')))
        """)
    Page<JournalExtraction> rechercher(@Param("type") TypeExtraction type, @Param("auteur") String auteur, Pageable pageable);
}
