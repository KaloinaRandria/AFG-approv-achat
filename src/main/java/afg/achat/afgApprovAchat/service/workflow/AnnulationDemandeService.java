package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere.StatutTransmissionFinance;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.paiement.PaiementDirect;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.BonSortieService;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.demande.ValidationDemandeService;
import afg.achat.afgApprovAchat.service.paiement.PaiementDirectService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.util.HistoriqueFinanceDemandeService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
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
 * d'article sorti du stock, pas de paiement. Sinon, {@link #engagement} dit ce
 * qu'il faut défaire d'abord. Elle est prononcée par le valideur des Moyens Généraux
 * (MOYENS_GENERAUX + CHECKER), jamais pour sa propre demande (quatre yeux, sauf ADMIN).</p>
 *
 * <p>Un paiement direct s'annule jusqu'à son paiement. Une fois transmis à la Finance, les Moyens
 * Généraux ne font que demander l'annulation : la Finance la confirme ({@link #confirmerParFinance})
 * ou la refuse ({@link #refuserParFinance}), et le paiement est bloqué en attendant.</p>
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
    private final PaiementDirectService paiementDirectService;
    private final HistoriqueFinanceDemandeService historiqueFinanceDemandeService;
    private final UtilisateurService utilisateurService;
    private final EmailSenderService ess;

    /** Demande validée, et utilisateur habilité à l'annuler (les engagements sont vérifiés à part). */
    public boolean peutAnnuler(DemandeMere demande, Utilisateur current, Authentication auth) {
        return demande.getStatut() == StatutDemande.VALIDE
                && Habilitations.peutValiderDemandeDe(auth, Habilitations.MG, current, demande.getDemandeur());
    }

    /** Ce qui engage déjà la demande et empêche de l'annuler ; vide si rien n'est engagé. */
    public Optional<String> engagement(DemandeMere demande) {
        if (demande.getStatutTransmissionFinance() == StatutTransmissionFinance.PAYEE) {
            return Optional.of("La demande est déjà payée par la Finance.");
        }
        if (paiementDirectService.getAnnulationEnAttente(demande).isPresent()) {
            return Optional.of("Son annulation est déjà demandée : elle attend la réponse de la Finance.");
        }
        return engagementHorsFinance(demande);
    }

    private Optional<String> engagementHorsFinance(DemandeMere demande) {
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

    /**
     * Annule la demande, ou demande à la Finance de confirmer si le paiement lui est déjà transmis.
     *
     * @return vrai si la demande est annulée, faux si l'annulation attend la réponse de la Finance
     */
    @Transactional
    public boolean annuler(DemandeMere demande, Utilisateur current, Authentication auth, String motif) {
        // Verrou partagé avec la création des bons, la transmission à la Finance et le paiement : les contrôles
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

        // Déjà transmise : seule la Finance sait si le paiement est parti, elle confirme ou refuse
        if (demande.getStatutTransmissionFinance() == StatutTransmissionFinance.TRANSMISE_FINANCE) {
            paiementDirectService.demanderAnnulation(demande, current, raison);
            historiqueFinanceDemandeService.logAnnulationDemandee(demande, current, raison);
            List<Utilisateur> financeUsers = utilisateurService.getUtilisateursByRole("FINANCE").stream()
                    .filter(u -> !Habilitations.estAuteur(u, current, demande.getDemandeur()))
                    .toList();
            WorkflowService.apresCommit(() -> ess.envoyerMailAnnulationAConfirmer(demande, current, raison, financeUsers));
            return false;
        }
        prononcer(demande, current, raison, current, raison);
        return true;
    }

    // ── Réponse de la Finance ────────────────────────────────────────────────

    /** Annulation en attente, et utilisateur Finance autre que son auteur et que le demandeur (sauf ADMIN). */
    public boolean peutRepondre(DemandeMere demande, Utilisateur current, Authentication auth) {
        return paiementDirectService.getAnnulationEnAttente(demande)
                .filter(pd -> peutRepondre(pd, demande, current, auth))
                .isPresent();
    }

    private static boolean peutRepondre(PaiementDirect pd, DemandeMere demande, Utilisateur current, Authentication auth) {
        return WorkflowService.hasFinanceAccess(auth)
                && Habilitations.respecteQuatreYeux(auth, current, pd.getAnnulationDemandeePar(), demande.getDemandeur());
    }

    /** La Finance certifie que rien n'est payé : la demande est annulée, au nom de qui l'a demandé. */
    @Transactional
    public void confirmerParFinance(DemandeMere demande, Utilisateur current, Authentication auth) {
        PaiementDirect pd = annulationARepondre(demande, current, auth);
        engagementHorsFinance(demande).ifPresent(e -> {
            throw new WorkflowException("Annulation impossible. " + e);
        });
        prononcer(demande, pd.getAnnulationDemandeePar(), pd.getMotifAnnulationDemandee(), current,
                "Annulation confirmée, aucun paiement fait");
    }

    /** La Finance refuse (par exemple : déjà payé) ; le paiement redevient à faire. Motif obligatoire. */
    @Transactional
    public void refuserParFinance(DemandeMere demande, Utilisateur current, Authentication auth, String motif) {
        PaiementDirect pd = annulationARepondre(demande, current, auth);
        String raison = motif == null ? "" : motif.trim();
        if (raison.isEmpty()) {
            throw new WorkflowException("Le motif du refus est obligatoire.");
        }
        Utilisateur auteur = pd.getAnnulationDemandeePar();
        paiementDirectService.refuserAnnulation(pd);
        historiqueFinanceDemandeService.logAnnulationRefusee(demande, current, raison);
        WorkflowService.apresCommit(() -> ess.envoyerMailAnnulationRefusee(demande, current, raison, auteur));
    }

    private PaiementDirect annulationARepondre(DemandeMere demande, Utilisateur current, Authentication auth) {
        demandeMereService.verrouillerEtRelire(demande);
        PaiementDirect pd = paiementDirectService.getAnnulationEnAttente(demande)
                .filter(p -> demande.getStatut() == StatutDemande.VALIDE)
                .orElseThrow(() -> new WorkflowException("Aucune annulation n'attend de réponse pour cette demande."));
        if (!peutRepondre(pd, demande, current, auth)) {
            throw new WorkflowException("La réponse est réservée à la Finance, hors l'auteur de la demande "
                    + "d'annulation et le demandeur.");
        }
        return pd;
    }

    /**
     * Annule la demande et son paiement direct éventuel.
     *
     * @param auteur           valideur M.G. qui a voulu l'annulation, avec son motif
     * @param acteur           auteur de la dernière action : le même, ou la Finance qui confirme
     * @param commentaireFinance texte de l'historique Finance
     */
    private void prononcer(DemandeMere demande, Utilisateur auteur, String motif, Utilisateur acteur,
                           String commentaireFinance) {
        demande.setMotifAnnulation(motif);
        demande.setAnnulePar(auteur);
        demande.setDateAnnulation(LocalDateTime.now());
        // Un paiement direct quitte la liste des paiements à faire ; son historique reste visible
        StatutTransmissionFinance finance = demande.getStatutTransmissionFinance();
        if (finance == StatutTransmissionFinance.TRANSMISE_FINANCE || finance == StatutTransmissionFinance.A_TRANSMETTRE) {
            paiementDirectService.annuler(demande);
            historiqueFinanceDemandeService.logPaiementAnnule(demande, acteur, commentaireFinance);
        }
        demandeMereService.appliquerDecisionGlobale(demande, StatutDemande.ANNULEE);

        List<Utilisateur> destinataires = destinataires(demande, auteur, acteur);
        validationDemandeService.logAnnulation(demande, auteur, motif);
        WorkflowService.apresCommit(() -> destinataires.forEach(u -> envoyerMail(demande, auteur, motif, u)));
    }

    /**
     * Le demandeur, ceux qui sont intervenus dans la validation et l'auteur de l'annulation, une fois
     * chacun, sauf la personne qui vient d'agir.
     */
    private List<Utilisateur> destinataires(DemandeMere demande, Utilisateur auteur, Utilisateur acteur) {
        Map<Integer, Utilisateur> parId = new LinkedHashMap<>();
        if (demande.getDemandeur() != null) parId.put(demande.getDemandeur().getId(), demande.getDemandeur());
        for (ValidationDemande v : validationDemandeService.getHistorique(demande)) {
            if (v.getValidateur() != null) parId.putIfAbsent(v.getValidateur().getId(), v.getValidateur());
        }
        if (auteur != null) parId.putIfAbsent(auteur.getId(), auteur);
        return parId.values().stream()
                .filter(u -> !Habilitations.estLaMemePersonne(u, acteur))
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
