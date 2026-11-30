package afg.achat.afgApprovAchat.repository.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.PosteCategoriePersonnel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PosteCategoriePersonnelRepo extends JpaRepository<PosteCategoriePersonnel, Integer> {
}
