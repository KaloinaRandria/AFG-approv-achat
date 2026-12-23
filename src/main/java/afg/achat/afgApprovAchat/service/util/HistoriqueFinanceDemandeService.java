package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.paiement.PaiementDirect;
import afg.achat.afgApprovAchat.model.util.HistoriqueFinanceDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.util.HistoriqueFinanceDemandeRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class HistoriqueFinanceDemandeService {
    @Autowired
    private HistoriqueFinanceDemandeRepo historiqueFinanceDemandeRepo;

    public void logTransmissionFinance(DemandeMere demande, Utilisateur utilisateur, String commentaire) {
        logAction(demande, utilisateur, HistoriqueFinanceDemande.ActionFinance.TRANSMISSION_FINANCE, commentaire);
    }

    /** Paiement direct abandonné avec l'annulation de la demande. */
    public void logPaiementAnnule(DemandeMere demande, Utilisateur utilisateur, String motif) {
        logAction(demande, utilisateur, HistoriqueFinanceDemande.ActionFinance.PAIEMENT_ANNULE, motif);
    }

    /** Les Moyens Généraux demandent à la Finance d'annuler un paiement transmis. */
    public void logAnnulationDemandee(DemandeMere demande, Utilisateur utilisateur, String motif) {
        logAction(demande, utilisateur, HistoriqueFinanceDemande.ActionFinance.ANNULATION_DEMANDEE, motif);
    }

    /** La Finance refuse l'annulation : le paiement reprend son cours. */
    public void logAnnulationRefusee(DemandeMere demande, Utilisateur utilisateur, String motif) {
        logAction(demande, utilisateur, HistoriqueFinanceDemande.ActionFinance.ANNULATION_REFUSEE, motif);
    }

    /** Paiement, avec le règlement saisi par la Finance (montant, cours, contre-valeur en ariary). */
    public void logPaiementEffectue(DemandeMere demande, Utilisateur utilisateur, String commentaire,
                                    PaiementDirect paiement) {
        String reglement = paiement != null ? paiement.getLibelleReglement() : "";
        String texte = reglement.isEmpty() ? commentaire
                : "Payé : " + reglement + (commentaire == null || commentaire.isBlank() ? "" : " — " + commentaire.trim());
        logAction(demande, utilisateur, HistoriqueFinanceDemande.ActionFinance.PAIEMENT_EFFECTUE, texte);
    }

    public List<HistoriqueFinanceDemande> getHistoriqueByDemande(DemandeMere demande) {
        return historiqueFinanceDemandeRepo.findByDemandeMereOrderByDateActionAsc(demande);
    }

    private void logAction(DemandeMere demande,
                           Utilisateur utilisateur,
                           HistoriqueFinanceDemande.ActionFinance action,
                           String commentaire) {
        HistoriqueFinanceDemande h = new HistoriqueFinanceDemande();
        h.setDemandeMere(demande);
        h.setUtilisateur(utilisateur);
        h.setActionFinance(action);
        h.setDateAction(LocalDateTime.now());
        h.setCommentaire(commentaire == null || commentaire.isBlank() ? null : commentaire.trim());
        historiqueFinanceDemandeRepo.save(h);
    }
}
