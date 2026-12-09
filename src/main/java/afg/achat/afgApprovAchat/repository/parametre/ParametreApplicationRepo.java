package afg.achat.afgApprovAchat.repository.parametre;

import afg.achat.afgApprovAchat.model.parametre.ParametreApplication;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParametreApplicationRepo extends JpaRepository<ParametreApplication, ParametreApplication.Code> {
}
