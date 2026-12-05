package afg.achat.afgApprovAchat.repository.paiement;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.paiement.PaiementDirect;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PaiementDirectRepo extends JpaRepository<PaiementDirect, Long>, JpaSpecificationExecutor<PaiementDirect> {

    Optional<PaiementDirect> findByDemande(DemandeMere demande);

    Optional<PaiementDirect> findByDemandeId(String demandeId);

    /** Paiements des demandes indiquées (une page de la liste des paiements directs). */
    java.util.List<PaiementDirect> findByDemandeIdIn(java.util.Collection<String> demandeIds);

    boolean existsByDemande(DemandeMere demande);
}
