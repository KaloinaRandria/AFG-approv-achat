package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere.StatutTransmissionFinance;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.BonSortieService;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.demande.ValidationDemandeService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Annulation d'une demande validée dont le besoin a disparu.
 *
 * <p>Elle n'est possible que tant que rien n'est engagé : pas de bon de commande actif, pas
 * d'article sorti du stock, pas de transmission à la Finance. Sinon, {@link #engagement} dit ce
 * qu'il faut défaire d'abord. Elle est prononcée par le valideur des Moyens Généraux
 * (MOYENS_GENERAUX + CHECKER), jamais pour sa propre demande (quatre yeux, sauf ADMIN).</p>
 *
 * <p>Une annulation est définitive et distincte d'un refus : la demande garde son numéro et ses
 * validations, avec le motif, l'auteur et la date de l'annulation.</p>
 */
@Service
@RequiredArgsConstructor
public class AnnulationDemandeService {

    private final DemandeMereService demandeMereService;
    private final BonCommandeService bonCommandeService;
    private final BonSortieService bonSortieService;
    private final ValidationDemandeService validationDemandeService;
    private final EmailSenderService ess;

    /** Demande validée, et utilisateur habilité à l'annuler (les engagements sont vérifiés à part). */
    public boolean peutAnnuler(DemandeMere demande, Utilisateur current, Authentication auth) {
        return demande.getStatut() == StatutDemande.VALIDE
                && Habilitations.peutValiderDemandeDe(auth, Habilitations.MG, current, demande.getDemandeur());
    }

    /** Ce qui engage déjà la demande et empêche de l'annuler ; vide si rien n'est engagé. */
    public Optional<String> engagement(DemandeMere demande) {
        StatutTransmissionFinance finance = demande.getStatutTransmissionFinance();
        if (finance == StatutTransmissionFinance.PAYEE) {
            return Optional.of("La demande est déjà payée.");
        }
        if (finance == StatutTransmissionFinance.TRANSMISE_FINANCE) {
            return Optional.of("La demande est déjà transmise à la Finance pour paiement.");
        }
        if (bonSortieService.aDesSorties(demande)) {
            return Optional.of("Des articles sont déjà sortis du stock : annulez d'abord les bons de sortie.");
        }
        List<String> bons = bonCommandeService.getNumerosBonsActifs(demande);
        if (!bons.isEmpty()) {
            return Optional.of("La demande figure sur un bon de commande non annulé (" + String.join(", ", bons)
                    + "). Un bon en brouillon peut être annulé ; un bon soumis doit d'abord être rejeté.");
        }
        return Optional.empty();
    }

    @Transactional
    public void annuler(DemandeMere demande, Utilisateur current, Authentication auth, String motif) {
        // Verrou partagé avec la création des bons et la transmission à la Finance : les contrôles
        // ci-dessous voient tout engagement enregistré juste avant
        demandeMereService.verrouillerEtRelire(demande);
        if (demande.getStatut() != StatutDemande.VALIDE) {
            throw new WorkflowException("Seule une demande validée peut être annulée.");
        }
        if (!peutAnnuler(demande, current, auth)) {
            throw new WorkflowException("L'annulation est réservée au validateur des Moyens Généraux, "
                    + "hors ses propres demandes.");
        }
        String raison = motif == null ? "" : motif.trim();
        if (raison.isEmpty()) {
            throw new WorkflowException("Le motif de l'annulation est obligatoire.");
        }
        engagement(demande).ifPresent(e -> {
            throw new WorkflowException("Annulation impossible. " + e);
        });

        demande.setMotifAnnulation(raison);
        demande.setAnnulePar(current);
        demande.setDateAnnulation(LocalDateTime.now());
        // Un paiement direct pas encore transmis quitte la liste des paiements à faire
        demande.setStatutTransmissionFinance(StatutTransmissionFinance.NON_CONCERNEE);
        demandeMereService.appliquerDecisionGlobale(demande, StatutDemande.ANNULEE);

        List<Utilisateur> destinataires = destinataires(demande, current);
        validationDemandeService.logAnnulation(demande, current, raison);
        WorkflowService.apresCommit(() -> destinataires.forEach(u -> envoyerMail(demande, current, raison, u)));
    }

    /** Le demandeur et ceux qui sont intervenus dans la validation, une fois chacun, sauf l'auteur. */
    private List<Utilisateur> destinataires(DemandeMere demande, Utilisateur auteur) {
        Map<Integer, Utilisateur> parId = new LinkedHashMap<>();
        if (demande.getDemandeur() != null) parId.put(demande.getDemandeur().getId(), demande.getDemandeur());
        for (ValidationDemande v : validationDemandeService.getHistorique(demande)) {
            if (v.getValidateur() != null) parId.putIfAbsent(v.getValidateur().getId(), v.getValidateur());
        }
        return parId.values().stream()
                .filter(u -> !Habilitations.estLaMemePersonne(u, auteur))
                .filter(u -> u.getMail() != null && !u.getMail().isBlank())
                .toList();
    }

    private void envoyerMail(DemandeMere demande, Utilisateur auteur, String motif, Utilisateur destinataire) {
        Map<String, Object> props = new HashMap<>();
        props.put("id",             demande.getId());
        props.put("destinataire",   destinataire);
        props.put("demandeur",      demande.getDemandeur());
        props.put("auteur",         auteur);
        props.put("motif",          motif);
        props.put("dateAnnulation", demande.getDateAnnulation().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")));
        ess.sendEmail(new Mail("annulationDemande", destinataire.getMail(),
                "[AFG Bank - Demande Achat] - Demande N°" + demande.getId() + " annulée", props));
    }
}
