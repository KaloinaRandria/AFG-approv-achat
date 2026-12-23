package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.util.CommentaireFinance;
import afg.achat.afgApprovAchat.model.util.EtapeWorkflow;
import afg.achat.afgApprovAchat.model.util.ModeTraitement;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.CentreBudgetaireService;
import afg.achat.afgApprovAchat.service.demande.DemandeFilleService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.demande.ValidationDemandeService;
import afg.achat.afgApprovAchat.service.interim.DroitDecision;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.util.CommentaireFinanceService;
import afg.achat.afgApprovAchat.service.util.ModeTraitementService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Règles du workflow de validation des demandes : droits, transitions,
 * contrôles propres à chaque étape, historique et notifications.
 *
 * <p>Chaque action est transactionnelle : tous les contrôles sont faits avant
 * la première écriture, et toute {@link WorkflowException} annule l'ensemble.
 * Les mails ne partent qu'après le commit.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowService {

    private final UtilisateurService utilisateurService;
    private final DemandeMereService demandeMereService;
    private final DemandeFilleService demandeFilleService;
    private final ValidationDemandeService validationDemandeService;
    private final PieceJointeWorkflowService pieceJointeService;
    private final CentreBudgetaireService centreBudgetaireService;
    private final ModeTraitementService modeTraitementService;
    private final CommentaireFinanceService commentaireFinanceService;
    private final EmailSenderService ess;
    private final afg.achat.afgApprovAchat.service.util.CoursOfficielService coursOfficielService;
    private final afg.achat.afgApprovAchat.service.demande.DeviseDemandeService deviseDemandeService;
    private final InterimService interimService;

    // ── Rôles ────────────────────────────────────────────────────────────────

    public static boolean hasRole(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> role.equals(a.getAuthority()));
    }

    public static boolean estBackoffice(Authentication auth) {
        return hasRole(auth, "ROLE_ADMIN") || hasRole(auth, "ROLE_AUDIT")
                || hasRole(auth, "ROLE_MOYENS_GENERAUX") || hasRole(auth, "ROLE_CONTROLEUR")
                || hasRole(auth, "ROLE_DFC") || hasRole(auth, "ROLE_SG");
    }

    public static boolean hasFinanceAccess(Authentication auth) {
        return hasRole(auth, "ROLE_FINANCE") || hasRole(auth, "ROLE_ADMIN");
    }

    public static boolean hasFinanceReadAccess(Authentication auth) {
        return hasFinanceAccess(auth) || hasRole(auth, "ROLE_FINANCE_CONSULT");
    }

    /** Transmission des paiements directs validés à la finance : validateur des Moyens Généraux. */
    public static boolean peutTransmettreFinance(Authentication auth) {
        return afg.achat.afgApprovAchat.service.securite.Habilitations.peutValider(auth,
                afg.achat.afgApprovAchat.service.securite.Habilitations.MG);
    }

    // ── Droits ───────────────────────────────────────────────────────────────

    /**
     * Droits propres d'abord ; à défaut, droits des titulaires que l'utilisateur remplace aujourd'hui
     * ({@code docs/plan-interim.md}). Ils sont recalculés à chaque appel : un intérim terminé ou révoqué
     * ne donne plus rien, sans attendre la reconnexion.
     */
    public DroitsDecision calculerDroits(DemandeMere demande, Utilisateur current, Authentication auth) {
        // Quatre yeux à toutes les étapes : le demandeur ne décide jamais de sa propre demande
        // (sauf l'administrateur aux étapes par rôle, comme partout dans l'application)
        boolean quatreYeux = Habilitations.respecteQuatreYeux(auth, current, demande.getDemandeur());
        DroitsDecision propres = droits(demande, current, role -> quatreYeux && Habilitations.aRole(auth, role),
                List.of());
        if (propres.auMoinsUn()) {
            return !hasRole(auth, "ROLE_ADMIN") && DroitDecision.tientUneAutreEtape(current, true, autresEtapes(demande)) ? bloques(propres) : propres;
        }

        DroitsDecision parInterim = droitsParInterim(demande, current, auth);
        if (!parInterim.auMoinsUn()) return propres;
        return DroitDecision.tientUneAutreEtape(current, false, autresEtapes(demande)) ? bloques(propres) : parInterim;
    }

    /** Droits d'une personne à l'étape actuelle, selon ses rôles et sa place auprès du demandeur. */
    private DroitsDecision droits(DemandeMere demande, Utilisateur personne, Predicate<String> aLeRole,
                                  List<Utilisateur> titulaires) {
        Integer demandeurId = demande.getDemandeur() != null ? demande.getDemandeur().getId() : null;
        boolean autre = demandeurId != null && !Habilitations.estAuteur(personne, demande.getDemandeur());
        // Le demandeur remplace son propre N+1 : le supérieur de celui-ci valide à sa place, en son nom
        boolean estNPlus1 = autre && (utilisateurService.getIdsUtilisateurVisible(personne.getId()).contains(demandeurId)
                || titulaires.isEmpty() && interimService.demandeursASuppleer(personne).contains(demandeurId));
        boolean estValidateurAssigne = autre
                && utilisateurService.getIdsUtilisateursAValider(personne.getId()).contains(demandeurId);

        int statut = demande.getStatut();
        return new DroitsDecision(
                estNPlus1,
                estValidateurAssigne,
                statut == StatutDemande.CREE && (estNPlus1 || estValidateurAssigne),
                decide(statut, EtapeWorkflow.VALIDATION_N1, aLeRole),
                decide(statut, EtapeWorkflow.VALIDATION_N2, aLeRole),
                decide(statut, EtapeWorkflow.VALIDATION_N3, aLeRole),
                decide(statut, EtapeWorkflow.VALIDATION_N4, aLeRole),
                decide(statut, EtapeWorkflow.DECISION_CODEP, aLeRole),
                titulaires, false
        );
    }

    private static boolean decide(int statut, EtapeWorkflow etape, Predicate<String> aLeRole) {
        return statut == etape.getStatut() && aLeRole.test(etape.getRoleValidateur());
    }

    /**
     * Droits des titulaires remplacés. Un rôle composé doit être porté en entier par le titulaire : on
     * ne combine jamais ses rôles avec ceux de l'intérimaire. L'audit ne décide jamais.
     */
    private DroitsDecision droitsParInterim(DemandeMere demande, Utilisateur current, Authentication auth) {
        DroitsDecision retenus = null;
        List<Utilisateur> titulaires = new java.util.ArrayList<>();
        for (Utilisateur t : Habilitations.estAudit(auth) ? List.<Utilisateur>of()
                : interimService.titulairesRemplacesPar(current)) {
            if (!Habilitations.respecteQuatreYeuxParInterim(current, t, demande.getDemandeur())) continue;
            DroitsDecision d = droits(demande, t, role -> Habilitations.compteARole(t, role), List.of(t));
            if (!d.auMoinsUn()) continue;
            titulaires.add(t);
            // Une demande n'a qu'une étape en cours : tous les titulaires retenus ont le même droit
            if (retenus == null || d.estNPlus1()) retenus = d;
        }
        if (retenus == null) return droitsVides();
        return new DroitsDecision(retenus.estNPlus1(), retenus.estValidateurAssigne(), retenus.n1(), retenus.mg(),
                retenus.controleur(), retenus.dfc(), retenus.sg(), retenus.codep(), List.copyOf(titulaires), false);
    }

    private static DroitsDecision droitsVides() {
        return new DroitsDecision(false, false, false, false, false, false, false, false, List.of(), false);
    }

    /** Mêmes liens avec le demandeur, mais aucune décision possible : une autre étape est déjà la sienne. */
    private static DroitsDecision bloques(DroitsDecision d) {
        return new DroitsDecision(d.estNPlus1(), d.estValidateurAssigne(), false, false, false, false, false, false,
                List.of(), true);
    }

    /**
     * Décisions des étapes franchies de cette demande ; le CODEP, enregistré par les M.G., n'est pas compté.
     *
     * <p>La décision d'une étape est sa dernière ligne d'approbation : les lignes précédentes, et toutes
     * celles de l'étape en cours, ne tracent que des modifications.</p>
     */
    private List<DroitDecision.DecisionPassee> autresEtapes(DemandeMere demande) {
        if (demande.getStatut() == StatutDemande.DECISION_CODEP) return List.of();
        Map<Integer, ValidationDemande> decisions = new HashMap<>();
        for (ValidationDemande v : validationDemandeService.getHistorique(demande)) {
            if (v.getEtape() != null && v.getEtape() != demande.getStatut() && v.getEtape() != StatutDemande.DECISION_CODEP
                    && v.getDecision() == ValidationDemande.DecisionValidation.APPROUVE) {
                decisions.put(v.getEtape(), v);
            }
        }
        return decisions.values().stream()
                .map(v -> new DroitDecision.DecisionPassee(v.getValidateur(), v.getTitulaire())).toList();
    }

    /**
     * Personne à inscrire comme remplacée ; {@code null} si l'utilisateur décide en son nom. L'intérimaire
     * doit l'avoir indiquée : il ne décide jamais pour quelqu'un sans l'avoir vu à l'écran.
     */
    private static Utilisateur titulaireChoisi(DroitsDecision droits, Integer titulaireId) {
        if (!droits.parInterim()) return null;
        return droits.titulaires().stream().filter(t -> titulaireId != null && t.getId() == titulaireId).findFirst()
                .orElseThrow(() -> new WorkflowException("Vous décidez par intérim : indiquez au nom de qui, "
                        + "après avoir rechargé la fiche."));
    }

    /** Droit de consulter une demande (fiche et pièces jointes). */
    public boolean aAccesDemande(DemandeMere demande, Utilisateur current, Authentication auth) {
        // Brouillon : visible uniquement par son créateur tant qu'il ne l'a pas soumis
        if (demande.estBrouillon()) return demande.estDemandeur(current);

        if (estBackoffice(auth)) return true;

        // L'IT sort le matériel informatique : il ouvre les demandes de matériel validées qui en contiennent
        if (afg.achat.afgApprovAchat.service.securite.Habilitations.aRole(auth,
                    afg.achat.afgApprovAchat.service.securite.DomaineSortie.IT.getRole())
                && demande.getStatut() == StatutDemande.VALIDE
                && demande.getTypeDemandeEffectif().isArticlesEnStock()
                && demandeFilleService.getDemandeFilleByDemandeMere(demande).stream()
                    .anyMatch(df -> df.getStatut() != StatutDemande.REFUSE
                            && afg.achat.afgApprovAchat.service.securite.DomaineSortie.de(df)
                               == afg.achat.afgApprovAchat.service.securite.DomaineSortie.IT)) {
            return true;
        }

        // Le validateur M.G. décide au CODEP : il ouvre les demandes qui l'attendent
        if (demande.getStatut() == StatutDemande.DECISION_CODEP
                && afg.achat.afgApprovAchat.service.securite.Habilitations.aRole(auth, EtapeWorkflow.DECISION_CODEP.getRoleValidateur())) {
            return true;
        }

        DemandeMere.StatutTransmissionFinance tf = demande.getStatutTransmissionFinance();

        // Le validateur M.G. transmet les paiements directs à la finance et en suit le paiement
        if (peutTransmettreFinance(auth) && tf != null
                && tf != DemandeMere.StatutTransmissionFinance.NON_CONCERNEE) {
            return true;
        }

        // La finance consulte les paiements directs qui lui ont été transmis, même annulés depuis
        if (hasFinanceReadAccess(auth)
                && (tf == DemandeMere.StatutTransmissionFinance.TRANSMISE_FINANCE
                || tf == DemandeMere.StatutTransmissionFinance.PAYEE
                || (tf == DemandeMere.StatutTransmissionFinance.ANNULEE
                    && demande.getDateTransmissionFinance() != null))) {
            return true;
        }

        Integer demandeurId = demande.getDemandeur() != null ? demande.getDemandeur().getId() : null;
        if (demandeurId == null) return false;
        return utilisateurService.getIdsUtilisateurVisible(current.getId()).contains(demandeurId)
                || utilisateurService.getIdsUtilisateursAValider(current.getId()).contains(demandeurId)
                || interimService.demandeursASuppleer(current).contains(demandeurId)
                || droitsParInterim(demande, current, auth).auMoinsUn()
                || aDecideParInterim(demande, current);
    }

    /** L'intérimaire garde la lecture des demandes qu'il a décidées, même après la fin de l'intérim. */
    private boolean aDecideParInterim(DemandeMere demande, Utilisateur current) {
        return validationDemandeService.getHistorique(demande).stream()
                .anyMatch(v -> v.getTitulaire() != null && Habilitations.estLaMemePersonne(v.getValidateur(), current));
    }

    // ── Décisions simultanées ────────────────────────────────────────────────

    /**
     * Une décision à la fois par demande : verrouille et relit la demande avant tout contrôle, puis
     * refuse si elle n'est plus à l'étape que le valideur avait sous les yeux. Sans ce dernier
     * contrôle, un ADMIN (ou un valideur de deux étapes) déciderait d'une étape qu'il n'a pas vue.
     */
    private void verrouiller(DemandeMere demande, Integer etapeVue) {
        demandeMereService.verrouillerEtRelire(demande);
        if (etapeVue != null && etapeVue != demande.getStatut()) {
            throw new WorkflowException("Cette demande a déjà été traitée par un autre valideur. "
                    + "Vérifiez son état avant de décider.");
        }
    }

    // ── Rejet ────────────────────────────────────────────────────────────────

    @Transactional
    public void rejeter(DemandeMere demande, Utilisateur current, Authentication auth, DecisionDemande cmd) {
        verrouiller(demande, cmd.etapeVue());
        Utilisateur titulaire = titulaireChoisi(exigerDroitDeDecision(demande, current, auth), cmd.titulaireId());

        String cmt = cmd.commentaireNettoye();
        if (cmt.isBlank()) {
            throw new WorkflowException("Le commentaire est obligatoire pour rejeter une demande.");
        }
        pieceJointeService.verifierFormats(cmd.piecesJointes());

        int etape = demande.getStatut();
        pieceJointeService.enregistrerPourDemande(cmd.piecesJointes(), demande, "PJ_REFUS");
        validationDemandeService.logRefus(demande, current, titulaire, cmt, etape);
        demandeMereService.appliquerDecisionGlobale(demande, StatutDemande.REFUSE);

        apresCommit(() -> envoyerMailRefus(demande, current, cmt, etape));
    }

    // ── Approbation ──────────────────────────────────────────────────────────

    /** Fait passer la demande à l'étape suivante ; renvoie le message de confirmation. */
    @Transactional
    public String approuver(DemandeMere demande, Utilisateur current, Authentication auth, DecisionDemande cmd) {
        verrouiller(demande, cmd.etapeVue());
        DroitsDecision droits = exigerDroitDeDecision(demande, current, auth);
        Utilisateur titulaire = titulaireChoisi(droits, cmd.titulaireId());
        pieceJointeService.verifierFormats(cmd.piecesJointes());

        EtapeWorkflow etape = EtapeWorkflow.fromStatut(demande.getStatut());

        if (droits.auMoinsUn()) {
            // ── 1. Contrôles propres à l'étape (avant toute écriture) ──
            Runnable completerDemande = switch (etape) {
                case VALIDATION_N1 -> preparerValidationMG(demande, current, titulaire, cmd);
                case VALIDATION_N2 -> preparerValidationControleur(demande, current, cmd);
                default -> () -> { };
            };

            // ── 2. Écritures ──
            List<String> pj = (etape == EtapeWorkflow.DECISION_CODEP)
                    ? pieceJointeService.enregistrerPourCodep(cmd.piecesJointes(), demande, etape.getPrefixePieceJointe())
                    : pieceJointeService.enregistrerPourDemande(cmd.piecesJointes(), demande, etape.getPrefixePieceJointe());
            validationDemandeService.journaliserPiecesJointes(demande, current, titulaire, etape.getStatut(), pj,
                    etape == EtapeWorkflow.DECISION_CODEP ? "CODEP" : "");

            completerDemande.run();
            EtapeWorkflow suivante = etape.suivante(demande.getTypeDemandeEffectif());
            passerALEtapeSuivante(demande, current, titulaire, cmd.commentaireNettoye(), etape, suivante);
            return messageApprobation(etape, suivante);
        }

        // Admin sans droit propre à l'étape : passage forcé, sans contrôles ni mails
        if (hasRole(auth, "ROLE_ADMIN")) {
            EtapeWorkflow suivante = etape.suivante(demande.getTypeDemandeEffectif());
            if (suivante == null) {
                throw new WorkflowException("Cette demande est déjà clôturée.");
            }
            // Seul contrôle maintenu : après les M.G., le taux est figé et doit venir de la Finance
            if (etape == EtapeWorkflow.VALIDATION_N1 && demande.isDeviseEtrangere()) {
                deviseDemandeService.figerCours(demande);
                demandeMereService.recalculerTotal(demande);
            }
            demandeMereService.appliquerDecisionGlobale(demande, suivante.getStatut());
            if (suivante == EtapeWorkflow.VALIDE) {
                demandeMereService.preparerTransmissionFinance(demande);
            }
            validationDemandeService.logValidation(demande, current, null, cmd.commentaireNettoye(), etape.getStatut());
            return "Statut mis à jour (ADMIN).";
        }

        throw new WorkflowException("Cette demande ne peut pas être traitée par vous.");
    }

    /**
     * Contrôles MG (prix, cours de la devise, OPEX/CAPEX, priorité, mode de traitement).
     * Renvoie les modifications à appliquer une fois tous les contrôles passés.
     */
    private Runnable preparerValidationMG(DemandeMere demande, Utilisateur current, Utilisateur titulaire,
                                          DecisionDemande cmd) {
        verifierPrixLignes(demande, "Impossible de valider");
        coursOfficielService.exiger(demande);
        DemandeMere.NatureDemande nature = parseNature(cmd.natureDemande());
        DemandeMere.PrioriteDemande priorite = parsePriorite(cmd.priorite());
        // Le type de demande impose le mode (matériel → M.G. avec bon de commande, Autre → paiement direct) ;
        // seules les anciennes demandes le font encore choisir aux M.G.
        ModeTraitement mode = imposeParLeType(demande)
                ? modeImpose(demande)
                : parseModeTraitement(cmd.modeTraitement());

        return () -> {
            demande.setNatureDemande(nature);
            appliquerPriorite(demande, current, titulaire, priorite);
            demande.setModeTraitement(mode);
            validationDemandeService.journaliser(demande, current, titulaire, demande.getStatut(),
                    "Ajout du mode de traitement : " + mode.getLibelle());
            deviseDemandeService.figerCours(demande);
            demandeMereService.recalculerTotal(demande);
        };
    }

    /** Contrôles du contrôleur de gestion (ligne budgétaire et commentaire obligatoires). */
    private Runnable preparerValidationControleur(DemandeMere demande, Utilisateur current, DecisionDemande cmd) {
        String ligne = cmd.ligneBudgetaire();
        if (ligne == null || ligne.isBlank()) {
            throw new WorkflowException("Ligne budgétaire obligatoire pour le contrôleur de gestion.");
        }
        String commentaire = cmd.commentaireControleur();
        if (commentaire == null || commentaire.isBlank()) {
            throw new WorkflowException("Le commentaire du contrôleur de gestion est obligatoire.");
        }
        CentreBudgetaire centre = null;
        try {
            centre = centreBudgetaireService.getCentreBudgetaireById(Integer.parseInt(ligne.trim()));
        } catch (NumberFormatException ignored) {
            // centre reste null
        }
        if (centre == null) {
            throw new WorkflowException("Ligne budgétaire invalide : " + ligne);
        }

        CentreBudgetaire centreRetenu = centre;
        return () -> {
            demande.setCentreBudgetaire(centreRetenu);
            CommentaireFinance cf = new CommentaireFinance();
            cf.setCommentateur(current);
            cf.setDemandeMere(demande);
            cf.setCommentaire(commentaire.trim());
            commentaireFinanceService.insertCommentaireFinance(cf);
        };
    }

    private void passerALEtapeSuivante(DemandeMere demande, Utilisateur current, Utilisateur titulaire, String cmt,
                                       EtapeWorkflow etape, EtapeWorkflow suivante) {
        demandeMereService.appliquerDecisionGlobale(demande, suivante.getStatut());
        if (suivante == EtapeWorkflow.VALIDE) {
            demandeMereService.preparerTransmissionFinance(demande);
        }
        validationDemandeService.logValidation(demande, current, titulaire, cmt, etape.getStatut());

        apresCommit(() -> {
            ess.envoyerMailDemandeur(demande, current, cmt, etape.getStatut(), suivante.getStatut());
            if (suivante == EtapeWorkflow.VALIDE) {
                ess.envoyerMailValidateur(demande, current, etape.getStatut(), suivante.getStatut(), null, null);
            } else {
                prevenirValideurs(demande, current, etape.getStatut(), suivante);
            }
        });
    }

    /** Mail « à valider » à chaque valideur de l'étape suivante et aux personnes qui les remplacent. */
    private void prevenirValideurs(DemandeMere demande, Utilisateur current, int etape, EtapeWorkflow suivante) {
        for (InterimService.Destinataire d : DroitDecision.sansDejaDecide(interimService.avecInterimaires(
                utilisateurService.getUtilisateursByRole(suivante.getRoleValidateur()), demande.getDemandeur()),
                autresEtapes(demande))) {
            ess.envoyerMailValidateur(demande, current, etape, suivante.getStatut(), d.personne(), d.titulaire());
        }
    }

    private static String messageApprobation(EtapeWorkflow etape, EtapeWorkflow suivante) {
        // Circuit raccourci par le type de demande : cette validation est la dernière
        if (suivante == EtapeWorkflow.VALIDE && etape != EtapeWorkflow.VALIDATION_N4) {
            return "Demande validée et finalisée par " + articleValidateur(etape) + ".";
        }
        return switch (etape) {
            case CREE           -> "Demande envoyée en validation N1 (MG).";
            case VALIDATION_N1  -> "Demande validée par les Moyens Généraux (N2).";
            case DECISION_CODEP -> "Demande validée par le Comité de dépense.";
            case VALIDATION_N2  -> "Demande validée par le contrôleur de gestion (N3).";
            case VALIDATION_N3  -> "Demande validée par la D.F.C., transmise au S.G.";
            case VALIDATION_N4  -> "Demande validée et finalisée par le S.G.";
            default             -> "Demande validée.";
        };
    }

    private static String articleValidateur(EtapeWorkflow etape) {
        return switch (etape) {
            case VALIDATION_N1  -> "les Moyens Généraux";
            case DECISION_CODEP -> "le Comité de dépense";
            case VALIDATION_N2  -> "le contrôleur de gestion";
            case VALIDATION_N3  -> "la D.F.C.";
            default             -> etape.getLibelleValidateur();
        };
    }

    // ── Envoi au CODEP ───────────────────────────────────────────────────────

    @Transactional
    public void envoyerAuCodep(DemandeMere demande, Utilisateur current, Authentication auth,
                               String natureDemande, String prioriteParam, String modeTraitement,
                               MultipartFile[] piecesJointes, Integer titulaireId) {
        // Réservé à une seule étape (M.G.) : le contrôle des droits suffit après la relecture
        verrouiller(demande, null);
        DroitsDecision droits = calculerDroits(demande, current, auth);
        if (!droits.mg()) {
            throw new WorkflowException("Vous ne pouvez pas envoyer cette demande au CODEP.");
        }
        Utilisateur titulaire = titulaireChoisi(droits, titulaireId);

        // ── 1. Contrôles ──
        verifierPrixLignes(demande, "Impossible d'envoyer au CODEP");
        coursOfficielService.exiger(demande);
        pieceJointeService.verifierFormats(piecesJointes);
        DemandeMere.NatureDemande nature = parseNature(natureDemande);
        DemandeMere.PrioriteDemande priorite = parsePriorite(prioriteParam);
        // Facultatif à l'envoi au CODEP : conservé seulement s'il a été renseigné
        // (le mode imposé par le type de demande l'emporte)
        ModeTraitement mode = imposeParLeType(demande)
                ? modeImpose(demande)
                : (modeTraitement == null || modeTraitement.isBlank())
                        ? null : parseModeTraitement(modeTraitement);

        // ── 2. Écritures ──
        int etape = demande.getStatut();
        demande.setNatureDemande(nature);
        appliquerPriorite(demande, current, titulaire, priorite);
        if (mode != null) {
            demande.setModeTraitement(mode);
            validationDemandeService.journaliser(demande, current, titulaire, etape,
                    "Ajout du mode de traitement : " + mode.getLibelle());
        }
        demande.setViaCodep(true);

        List<String> pj = pieceJointeService.enregistrerPourCodep(piecesJointes, demande, "PJ_CODEP");
        validationDemandeService.journaliserPiecesJointes(demande, current, titulaire, etape, pj, "");

        deviseDemandeService.figerCours(demande);
        demandeMereService.recalculerTotal(demande);
        demandeMereService.appliquerDecisionGlobale(demande, StatutDemande.DECISION_CODEP);
        validationDemandeService.logValidation(demande, current, titulaire, "Envoi au CODEP", etape);

        apresCommit(() -> prevenirValideurs(demande, current, etape, EtapeWorkflow.DECISION_CODEP));
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private DroitsDecision exigerDroitDeDecision(DemandeMere demande, Utilisateur current, Authentication auth) {
        // Aucune décision (même forcée par l'admin) sur un brouillon : il n'est pas encore soumis
        if (demande.estBrouillon()) {
            throw new WorkflowException("Cette demande est un brouillon : elle n'a pas encore été soumise.");
        }
        // Une demande terminée ne se décide plus, même par l'admin : après validation, elle s'annule
        // (AnnulationDemandeService), avec le contrôle des engagements
        if (EtapeWorkflow.fromStatut(demande.getStatut()).estTerminale()) {
            throw new WorkflowException("Cette demande est déjà clôturée.");
        }
        DroitsDecision droits = calculerDroits(demande, current, auth);
        if (!droits.auMoinsUn() && !hasRole(auth, "ROLE_ADMIN")) {
            if (Habilitations.estAuteur(current, demande.getDemandeur())) {
                throw new WorkflowException("Vous ne pouvez pas décider de votre propre demande : "
                        + "un autre valideur doit la traiter.");
            }
            if (droits.dejaDecide()) {
                throw new WorkflowException("Vous avez déjà décidé d'une autre étape de cette demande : "
                        + "avec un intérim, une autre personne doit décider de celle-ci.");
            }
            throw new WorkflowException("Cette demande ne peut pas être traitée par vous.");
        }
        return droits;
    }

    private void verifierPrixLignes(DemandeMere demande, String prefixeMessage) {
        List<String> sansPrix = demandeFilleService.getDemandeFilleByDemandeMere(demande).stream()
                .filter(l -> l.getStatut() != StatutDemande.REFUSE)
                .filter(l -> l.getPrixUnitaire() == null || l.getPrixUnitaire() <= 0)
                .map(WorkflowService::libelleLigne)
                .toList();
        if (!sansPrix.isEmpty()) {
            throw new WorkflowException(prefixeMessage + " : les articles suivants n'ont pas de prix unitaire : "
                    + String.join(", ", sansPrix));
        }
    }

    private static String libelleLigne(DemandeFille l) {
        return l.getArticle() != null
                ? l.getArticle().getCodeArticle() + " - " + l.getArticle().getDesignation()
                : "Article inconnu";
    }

    private static DemandeMere.NatureDemande parseNature(String natureDemande) {
        String nd = (natureDemande == null) ? "" : natureDemande.trim().toUpperCase();
        if (nd.isBlank()) {
            throw new WorkflowException("Veuillez choisir la nature de la demande (OPEX/CAPEX) avant de valider.");
        }
        try {
            return DemandeMere.NatureDemande.valueOf(nd);
        } catch (IllegalArgumentException ex) {
            throw new WorkflowException("Nature de demande invalide : " + natureDemande);
        }
    }

    /** Priorité facultative : {@code null} si non fournie. */
    private static DemandeMere.PrioriteDemande parsePriorite(String priorite) {
        if (priorite == null || priorite.isBlank()) return null;
        try {
            return DemandeMere.PrioriteDemande.valueOf(priorite.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new WorkflowException("Priorité invalide : " + priorite);
        }
    }

    private ModeTraitement parseModeTraitement(String modeTraitement) {
        if (modeTraitement == null || modeTraitement.isBlank()) {
            throw new WorkflowException("Le mode de traitement est obligatoire.");
        }
        ModeTraitement mt = null;
        try {
            mt = modeTraitementService.getModeTraitementById(Integer.parseInt(modeTraitement.trim()));
        } catch (NumberFormatException ignored) {
            // mt reste null
        }
        if (mt == null) {
            throw new WorkflowException("Mode de traitement invalide : " + modeTraitement);
        }
        return mt;
    }

    private static boolean imposeParLeType(DemandeMere demande) {
        return demande.getTypeDemandeEffectif().getModeTraitement() != null;
    }

    private ModeTraitement modeImpose(DemandeMere demande) {
        ModeTraitement mt = modeTraitementService.getModeImpose(demande.getTypeDemandeEffectif());
        if (mt == null) {
            throw new WorkflowException("Le mode de traitement « "
                    + demande.getTypeDemandeEffectif().getModeTraitement().getLibelle() + " » n'est pas paramétré.");
        }
        return mt;
    }

    /** Change la priorité (sans sauvegarder) et l'historise si elle a changé. */
    private void appliquerPriorite(DemandeMere demande, Utilisateur auteur, Utilisateur titulaire,
                                   DemandeMere.PrioriteDemande nouvelle) {
        if (nouvelle == null || nouvelle == demande.getPriorite()) return;
        String ancienne = demande.getPriorite() != null ? demande.getPriorite().name() : "N/A";
        demande.setPriorite(nouvelle);
        validationDemandeService.journaliser(demande, auteur, titulaire, demande.getStatut(),
                "Modification de priorité : " + ancienne + " → " + nouvelle.name());
    }

    private void envoyerMailRefus(DemandeMere demande, Utilisateur validateur, String cmt, int etape) {
        Map<String, Object> props = new HashMap<>();
        props.put("id",           demande.getId());
        props.put("demandeur",    demande.getDemandeur());
        props.put("validateur",   validateur);
        props.put("commentaire",  cmt);
        props.put("dateDecision", LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")));
        props.put("etape",        StatutDemande.getLibelle(etape));

        ess.sendEmail(new Mail(
                "refusDemande",
                demande.getDemandeur().getMail(),
                "[AFG/MADA] - Votre demande a été refusée",
                props
        ));
    }

    /** Exécute l'action après le commit de la transaction courante (ou tout de suite s'il n'y en a pas). */
    static void apresCommit(Runnable action) {
        Runnable sansEchec = () -> {
            try {
                action.run();
            } catch (Exception e) {
                log.error("Échec de l'envoi des notifications du workflow", e);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sansEchec.run();
                }
            });
        } else {
            sansEchec.run();
        }
    }
}
