package afg.achat.afgApprovAchat.repository.util;

import afg.achat.afgApprovAchat.model.util.Devise;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DeviseRepo extends JpaRepository<Devise, Integer> {

    java.util.Optional<Devise> findByAcronymeIgnoreCase(String acronyme);

    long countByCoursProposeIsNotNull();

    /** Enregistre un cours proposé, sans toucher au cours officiel (même modifié entre-temps). */
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("""
        UPDATE Devise d SET d.coursPropose = :cours, d.dateCoursPropose = :date, d.sourceCoursPropose = :source
        WHERE d.id = :id
        """)
    void proposerCours(@org.springframework.data.repository.query.Param("id") int id,
                       @org.springframework.data.repository.query.Param("cours") double cours,
                       @org.springframework.data.repository.query.Param("date") java.time.LocalDateTime date,
                       @org.springframework.data.repository.query.Param("source") String source);
}
