package afg.achat.afgApprovAchat.service.audit;

import afg.achat.afgApprovAchat.model.audit.DomaineAudit;

import java.time.LocalDateTime;

/**
 * Point relevé par un contrôle, à examiner.
 *
 * @param date    {@code null} pour un contrôle sur l'état actuel
 * @param cible   identifiant de la fiche à ouvrir
 * @param montant en ariary, {@code null} si inconnu ou sans objet
 */
public record Constat(LocalDateTime date, DomaineAudit domaine, String cible, String reference, String personne,
                      String detail, Double montant) {

    public String getLien() {
        return domaine.lien(cible);
    }
}
