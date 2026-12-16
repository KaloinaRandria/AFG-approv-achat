package afg.achat.afgApprovAchat.service.paiement;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.paiement.PaiementDirect;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.paiement.PaiementDirectRepo;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Paiements directs : les Moyens Généraux transmettent la demande validée à la Finance, qui la paie.
 *
 * <p>Taux de change : celui de la demande (copié quand les Moyens Généraux choisissent la devise)
 * n'est qu'indicatif. Le taux réel est saisi par la Finance au paiement ({@link Reglement}) et
 * enregistré sur le paiement avec le montant payé en ariary.</p>
 */
@Service
@RequiredArgsConstructor
public class PaiementDirectService {

    /**
     * Règlement saisi par la Finance.
     *
     * @param montantPaye montant payé, dans la devise de la demande ; vide = montant attendu
     * @param tauxChange  cours de la devise en ariary ; obligatoire pour une devise étrangère,
     *                    ignoré (1) pour l'ariary
     * @param dateTaux    date de ce cours ; vide = aujourd'hui
     */
    public record Reglement(Double montantPaye, Double tauxChange, LocalDate dateTaux) {}

    /** Montant en ariary, au centime. */
    public static double enAriary(double montant, double taux) {
        return Math.round(montant * taux * 100) / 100.0;
    }

    private final PaiementDirectRepo paiementDirectRepo;

    public Optional<PaiementDirect> getPaiementDirectParDemande(DemandeMere demande) {
        if (demande == null) return Optional.empty();
        return paiementDirectRepo.findByDemande(demande);
    }

    public Optional<PaiementDirect> getPaiementDirectParDemandeId(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        return paiementDirectRepo.findByDemandeId(id);
    }

    /** Règlement saisi par la Finance, par identifiant de demande (paiements payés avec un taux). */
    public java.util.Map<String, String> reglementsParDemande(java.util.Collection<DemandeMere> demandes) {
        if (demandes == null || demandes.isEmpty()) return java.util.Map.of();
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (PaiementDirect pd : paiementDirectRepo.findByDemandeIdIn(
                demandes.stream().map(DemandeMere::getId).toList())) {
            if (pd.isReglementSaisi()) m.put(pd.getDemande().getId(), pd.getLibelleReglement());
        }
        return m;
    }

    @Transactional
    public PaiementDirect creerPaiementDirectPourDemande(DemandeMere demande) {
        if (demande == null) return null;
        return paiementDirectRepo.findByDemande(demande)
                .orElseGet(() -> {
                    PaiementDirect pd = new PaiementDirect();
                    pd.setDemande(demande);
                    pd.setStatut(PaiementDirect.StatutPaiementDirect.A_TRANSMETTRE);
                    pd.setMontant(demande.getTotalEstime() != null ? demande.getTotalEstime() : demande.getTotalPrix());
                    return paiementDirectRepo.save(pd);
                });
    }

    @Transactional
    public boolean transmettreAFinance(DemandeMere demande, Utilisateur transmetteur, String commentaire) {
        if (demande == null || demande.getStatut() != StatutDemande.VALIDE) {
            return false;
        }

        PaiementDirect pd = creerPaiementDirectPourDemande(demande);
        if (pd == null || pd.getStatut() != PaiementDirect.StatutPaiementDirect.A_TRANSMETTRE) {
            return false;
        }

        pd.setStatut(PaiementDirect.StatutPaiementDirect.TRANSMISE_FINANCE);
        pd.setTransmisPar(transmetteur);
        pd.setDateTransmission(LocalDateTime.now());
        pd.setCommentaireTransmission(commentaire == null || commentaire.isBlank() ? null : commentaire.trim());
        paiementDirectRepo.save(pd);

        // Rétrocompatibilité sur l'entité DemandeMere
        demande.setStatutTransmissionFinance(DemandeMere.StatutTransmissionFinance.TRANSMISE_FINANCE);
        demande.setTransmisFinancePar(transmetteur);
        demande.setDateTransmissionFinance(pd.getDateTransmission());
        demande.setCommentaireTransmissionFinance(pd.getCommentaireTransmission());

        return true;
    }

    /**
     * Enregistre le paiement de la demande au taux saisi par la Finance.
     *
     * @return faux si la demande n'est pas validée ou pas transmise à la Finance
     * @throws IllegalArgumentException si une annulation attend la réponse de la Finance, ou si le
     *                                  montant ou le taux saisi n'est pas valable (message
     *                                  à afficher)
     */
    @Transactional
    public boolean marquerCommePayee(DemandeMere demande, Utilisateur utilisateur, String commentaire,
                                     Reglement reglement) {
        if (demande == null || demande.getStatut() != StatutDemande.VALIDE) {
            return false;
        }

        PaiementDirect pd = creerPaiementDirectPourDemande(demande);
        if (pd == null || pd.getStatut() != PaiementDirect.StatutPaiementDirect.TRANSMISE_FINANCE) {
            return false;
        }

        if (pd.isAnnulationEnAttente()) {
            throw new IllegalArgumentException("Les Moyens Généraux ont demandé l'annulation de cette demande : "
                    + "confirmez-la ou refusez-la avant d'enregistrer un paiement.");
        }

        Reglement r = reglement != null ? reglement : new Reglement(null, null, null);
        double montantPaye = r.montantPaye() != null ? r.montantPaye()
                : pd.getMontant() != null ? pd.getMontant() : 0;
        if (montantPaye <= 0) {
            throw new IllegalArgumentException("Le montant payé doit être supérieur à zéro.");
        }
        double taux;
        if (demande.isDeviseEtrangere()) {
            if (r.tauxChange() == null || r.tauxChange() <= 0) {
                throw new IllegalArgumentException("Le taux en ariary de la devise "
                        + demande.getCodeDevise() + " est obligatoire.");
            }
            taux = r.tauxChange();
        } else {
            taux = 1;
        }
        LocalDateTime maintenant = LocalDateTime.now();

        pd.setDevise(demande.getDevise());
        pd.setMontantPaye(Math.round(montantPaye * 100) / 100.0);
        pd.setTauxChange(taux);
        pd.setDateTaux(r.dateTaux() != null ? r.dateTaux() : maintenant.toLocalDate());
        pd.setMontantPayeAriary(enAriary(pd.getMontantPaye(), taux));

        pd.setStatut(PaiementDirect.StatutPaiementDirect.PAYEE);
        pd.setPayePar(utilisateur);
        pd.setDatePaiement(maintenant);
        pd.setCommentairePaiement(commentaire == null || commentaire.isBlank() ? null : commentaire.trim());
        paiementDirectRepo.save(pd);

        // Rétrocompatibilité sur l'entité DemandeMere
        demande.setStatutTransmissionFinance(DemandeMere.StatutTransmissionFinance.PAYEE);

        return true;
    }

    /** Demande d'annulation d'un paiement transmis : il est bloqué jusqu'à la réponse de la Finance. */
    @Transactional
    public void demanderAnnulation(DemandeMere demande, Utilisateur auteur, String motif) {
        PaiementDirect pd = paiementDirectRepo.findByDemande(demande)
                .filter(p -> p.getStatut() == PaiementDirect.StatutPaiementDirect.TRANSMISE_FINANCE)
                .orElseThrow(() -> new IllegalStateException("Paiement direct non transmis : " + demande.getId()));
        pd.setAnnulationDemandeePar(auteur);
        pd.setDateAnnulationDemandee(LocalDateTime.now());
        pd.setMotifAnnulationDemandee(motif);
        paiementDirectRepo.save(pd);
    }

    /** Annulation refusée par la Finance : le paiement redevient à faire. */
    @Transactional
    public void refuserAnnulation(PaiementDirect pd) {
        pd.setAnnulationDemandeePar(null);
        pd.setDateAnnulationDemandee(null);
        pd.setMotifAnnulationDemandee(null);
        paiementDirectRepo.save(pd);
    }

    /** Paiement transmis dont l'annulation attend la réponse de la Finance. */
    public Optional<PaiementDirect> getAnnulationEnAttente(DemandeMere demande) {
        return getPaiementDirectParDemande(demande).filter(PaiementDirect::isAnnulationEnAttente);
    }

    /**
     * Abandonne le paiement d'une demande annulée. Les informations de transmission sont gardées.
     * L'appelant a verrouillé la demande et vérifié qu'elle n'est pas payée.
     *
     * @throws IllegalStateException si le paiement est déjà fait
     */
    @Transactional
    public void annuler(DemandeMere demande) {
        paiementDirectRepo.findByDemande(demande).ifPresent(pd -> {
            if (pd.getStatut() == PaiementDirect.StatutPaiementDirect.PAYEE) {
                throw new IllegalStateException("Paiement direct déjà payé : " + demande.getId());
            }
            pd.setStatut(PaiementDirect.StatutPaiementDirect.ANNULE);
            paiementDirectRepo.save(pd);
        });
        demande.setStatutTransmissionFinance(DemandeMere.StatutTransmissionFinance.ANNULEE);
    }

}
