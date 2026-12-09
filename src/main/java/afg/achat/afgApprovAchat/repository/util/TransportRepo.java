package afg.achat.afgApprovAchat.repository.util;

import afg.achat.afgApprovAchat.model.util.Transport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TransportRepo extends JpaRepository<Transport, Integer> {

    @Query("SELECT t FROM Transport t ORDER BY t.type")
    List<Transport> findAllOrdonnes();
}
