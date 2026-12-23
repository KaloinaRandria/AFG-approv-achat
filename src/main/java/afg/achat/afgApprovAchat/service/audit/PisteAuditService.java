package afg.achat.afgApprovAchat.service.audit;

import afg.achat.afgApprovAchat.model.audit.DomaineAudit;
import afg.achat.afgApprovAchat.model.audit.PisteAudit;
import afg.achat.afgApprovAchat.repository.audit.PisteAuditRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Piste d'audit : tous les historiques de l'application, du plus récent au plus ancien. */
@Service
@RequiredArgsConstructor
public class PisteAuditService {

    private final PisteAuditRepo repo;

    @Transactional(readOnly = true)
    public Page<PisteAudit> rechercher(DomaineAudit domaine, String auteur, String texte, Periode periode, Pageable pageable) {
        return repo.rechercher(domaine, auteur == null ? "" : auteur.trim(), texte == null ? "" : texte.trim(),
                periode.debut(), periode.fin(), pageable);
    }
}
