package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.PaiementMission;
import afg.achat.afgApprovAchat.model.perdiem.PaiementMission.ModeReglement;
import afg.achat.afgApprovAchat.model.perdiem.PaiementMission.Type;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.PaiementMissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.ValidationMissionRepo;
import afg.achat.afgApprovAchat.service.interim.DroitDecision;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/**
 * Lot 5 du per diem (docs/plan-per-diem-lot5.md) : après l'émission de l'ordre de mission.
 *
 * <pre>
 * EMISE ── Finance paie l'avance ──▶ PAYEE ── RH MAKER saisit le décompte de retour
 *   ├─ conforme ─────────────────────────────────────────────────────────────▶ CLOTUREE
 *   └─ écart ─▶ REGULARISATION_DRH ── DRH valide ─▶ SOLDE_A_REGLER ── Finance règle ─▶ CLOTUREE
 *                                  └─ DRH renvoie ─▶ PAYEE
 * EMISE / PAYEE ── RH MAKER annule ─▶ ANNULEE (+ reversement si l'avance était payée)
 * </pre>
 *
 * <p>Avance = 100 % du per diem. Le décompte applique le taux journalier figé sur la mission aux dates
 * réelles. Quatre yeux : personne n'agit sur sa propre mission ; le DRH ne valide pas un décompte
 * qu'il a saisi. Actions simultanées : mission verrouillée et relue avant tout contrôle
 * ({@link VerrouMission}).</p>
 */
@Service
@RequiredArgsConstructor
public class MissionReglementService {

    /** Rôle de la Finance qui règle les paiements ; FINANCE_CONSULT consulte seulement. */
    public static final String FINANCE = "FINANCE";
    public static final String FINANCE_CONSULT = "FINANCE_CONSULT";

    private static final DateTimeFormatter JJ_MM_AAAA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final MissionRepo missionRepo;
    private final PaiementMissionRepo paiementRepo;
    private final ValidationMissionRepo validationRepo;
    private final MissionNotificationService notificationService;
    private final VerrouMission verrouMission;
    private final InterimService interimService;

    // ── Droits ───────────────────────────────────────────────────────────────

    /** Finance (règlement) ou administrateur. */
    public static boolean estFinance(Authentication auth) {
        return Habilitations.estAdmin(auth) || Habilitations.aRole(auth, FINANCE);
    }

    /** Consultation des missions émises et de leurs paiements par la Finance. */
    public static boolean peutConsulterPaiements(Authentication auth) {
        return estFinance(auth) || Habilitations.aRole(auth, FINANCE_CONSULT);
    }

    /** Régler le paiement en attente : Finance, pas sur sa propre mission. */
    public static boolean peutRegler(Mission m, Utilisateur u, Authentication auth) {
        return m != null && estFinance(auth)
                && (m.getStatut() == EtapeMission.EMISE || m.getStatut() == EtapeMission.SOLDE_A_REGLER
                    || m.getStatut() == EtapeMission.ANNULEE)
                && Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire());
    }

    /** Saisir le décompte de retour : RH MAKER, mission partie, avance payée, pas sa propre mission. */
    public static boolean peutRegulariser(Mission m, Utilisateur u, Authentication auth, LocalDate aujourdhui) {
        return m != null && m.getStatut() == EtapeMission.PAYEE && MissionService.peutSaisir(auth)
                && m.getDateDepartAller() != null && !m.getDateDepartAller().isAfter(aujourdhui)
                && Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire());
    }

    /** Valider ou renvoyer le décompte en son nom : DRH (RH + CHECKER), ni le missionnaire ni l'auteur du décompte. */
    public static boolean peutValiderDecompte(Mission m, Utilisateur u, Authentication auth) {
        return m != null && m.getStatut() == EtapeMission.REGULARISATION_DRH
                && Habilitations.peutValiderDemandeDe(auth, Habilitations.RH, u, m.getMissionnaire(), m.getRegularisePar());
    }

    /** Annuler la mission : RH MAKER, ordre de mission émis, avant le décompte de retour. */
    public static boolean peutAnnuler(Mission m, Utilisateur u, Authentication auth) {
        return m != null && (m.getStatut() == EtapeMission.EMISE || m.getStatut() == EtapeMission.PAYEE)
                && MissionService.peutSaisir(auth)
                && Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire());
    }

    // ── Lecture ──────────────────────────────────────────────────────────────

    public List<PaiementMission> paiements(Mission m) {
        return paiementRepo.deLaMission(m.getId());
    }

    public Optional<PaiementMission> paiementEnAttente(Mission m) {
        return paiementRepo.enAttente(m.getId());
    }

    // ── Avance (à l'émission de l'ordre de mission) ──────────────────────────

    /** Crée l'avance à payer (100 % du per diem) : appelé à la validation du S.G. */
    public PaiementMission creerAvance(Mission m) {
        if (m.getMontantPerDiem() == null || m.getMontantPerDiem().signum() <= 0 || m.getDevise() == null) {
            throw new IllegalStateException("Mission " + m.getId() + " : per diem non calculé, avance impossible.");
        }
        return paiementRepo.save(new PaiementMission(m, Type.AVANCE, m.getMontantPerDiem(), m.getDevise()));
    }

    // ── Règlement par la Finance ─────────────────────────────────────────────

    /**
     * La Finance règle le paiement en attente de la mission (avance, complément ou reversement reçu).
     * Avance → {@link EtapeMission#PAYEE} ; solde → {@link EtapeMission#CLOTUREE} ; reversement d'une
     * mission annulée → la mission reste annulée.
     */
    @Transactional
    public Mission regler(String idMission, EtapeMission etapeVue, Utilisateur u, Authentication auth, ModeReglement mode,
                          String reference, LocalDate dateReglement, String commentaire) {
        Mission m = verrouMission.verrouiller(idMission, etapeVue);
        if (!estFinance(auth)) {
            throw new AccessDeniedException("Le règlement est réservé à la Finance.");
        }
        if (!Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire())) {
            throw new AccessDeniedException("Vous ne pouvez pas régler le per diem de votre propre mission.");
        }
        PaiementMission p = paiementRepo.enAttente(m.getId())
                .orElseThrow(() -> new IllegalArgumentException("Aucun paiement à régler pour cette mission."));
        if (mode == null) {
            throw new IllegalArgumentException("Le mode de règlement est obligatoire.");
        }
        LocalDate date = dateReglement != null ? dateReglement : LocalDate.now();
        if (date.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La date de règlement ne peut pas être dans le futur.");
        }

        p.setStatut(PaiementMission.Statut.REGLE);
        p.setModeReglement(mode);
        p.setReference(texte(reference));
        p.setDateReglement(date);
        p.setReglePar(u);
        p.setCommentaire(texte(commentaire));
        paiementRepo.save(p);

        EtapeMission etape = m.getStatut();
        if (p.getType() == Type.AVANCE) {
            m.setStatut(EtapeMission.PAYEE);
        } else if (etape == EtapeMission.SOLDE_A_REGLER) {
            m.setStatut(EtapeMission.CLOTUREE);
        }
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, etape, Decision.PAIEMENT, u,
                p.getType().getLibelle() + " : " + montant(p) + " (" + mode.getLibelle().toLowerCase()
                        + (p.getReference() != null ? ", réf. " + p.getReference() : "") + ")"
                        + (p.getCommentaire() != null ? " — " + p.getCommentaire() : "")));
        notificationService.decision(enregistree, v);
        return enregistree;
    }

    // ── Décompte de retour ───────────────────────────────────────────────────

    /**
     * Le RH MAKER saisit les dates réelles de la mission. Per diem réel = nb de jours réels × taux figé.
     * Conforme (même montant) → {@link EtapeMission#CLOTUREE} ; sinon → {@link EtapeMission#REGULARISATION_DRH},
     * avec un commentaire obligatoire (prolongation, retour anticipé…).
     */
    @Transactional
    public Mission saisirDecompte(String idMission, EtapeMission etapeVue, Utilisateur u, Authentication auth,
                                  LocalDate departReel, LocalDate retourReel, String commentaire) {
        Mission m = verrouMission.verrouiller(idMission, etapeVue);
        if (m.getStatut() != EtapeMission.PAYEE) {
            throw new IllegalArgumentException("Le décompte de retour se saisit une fois l'avance payée.");
        }
        if (!peutRegulariser(m, u, auth, LocalDate.now())) {
            if (!MissionService.peutSaisir(auth)) {
                throw new AccessDeniedException("Seuls les RH (MAKER) saisissent le décompte de retour.");
            }
            if (!Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire())) {
                throw new AccessDeniedException("Vous ne pouvez pas saisir le décompte de votre propre mission.");
            }
            throw new IllegalArgumentException("Le décompte de retour se saisit après le départ en mission ("
                    + m.getDateDepartAller().format(JJ_MM_AAAA) + ").");
        }
        if (departReel == null || retourReel == null) {
            throw new IllegalArgumentException("Les dates réelles de départ et de retour sont obligatoires.");
        }
        if (retourReel.isBefore(departReel)) {
            throw new IllegalArgumentException("Le retour réel ne peut pas précéder le départ réel.");
        }
        if (retourReel.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Le retour réel ne peut pas être dans le futur : saisir le décompte au retour.");
        }

        int nbJoursReels = CalculPerDiem.nbJours(departReel, retourReel);
        BigDecimal montantReel = CalculPerDiem.montant(nbJoursReels, m.getTauxJournalier());
        m.setDateDepartReelle(departReel);
        m.setDateRetourReelle(retourReel);
        m.setNbJoursReels(nbJoursReels);
        m.setMontantReel(montantReel);
        m.setRegularisePar(u);
        m.setDateRegularisation(LocalDateTime.now());

        boolean conforme = m.ecartRegularisation().signum() == 0;
        String motif = texte(commentaire);
        if (!conforme && motif == null) {
            throw new IllegalArgumentException("Indiquez la raison de l'écart (prolongation, retour anticipé…).");
        }
        m.setStatut(conforme ? EtapeMission.CLOTUREE : EtapeMission.REGULARISATION_DRH);
        Mission enregistree = missionRepo.save(m);
        validationRepo.save(new ValidationMission(enregistree, EtapeMission.PAYEE, Decision.REGULARISATION, u,
                nbJoursReels + " jour(s) réel(s), du " + departReel.format(JJ_MM_AAAA) + " au " + retourReel.format(JJ_MM_AAAA)
                        + (conforme ? " : conforme, mission clôturée" : " : écart de " + montantSigne(enregistree))
                        + (motif != null ? " — " + motif : "")));
        if (!conforme) {
            notificationService.aValider(enregistree);
        }
        return enregistree;
    }

    /** Le DRH valide le décompte : complément ou reversement à régler par la Finance. */
    @Transactional
    public Mission validerDecompte(String idMission, EtapeMission etapeVue, Utilisateur u, Authentication auth,
                                   String commentaire, Integer titulaireId) {
        Mission m = decompteAValider(idMission, etapeVue);
        Utilisateur titulaire = verifierDroitDecompte(m, u, auth, titulaireId);
        BigDecimal ecart = m.ecartRegularisation();
        Type type = ecart.signum() > 0 ? Type.COMPLEMENT : Type.REVERSEMENT;
        paiementRepo.save(new PaiementMission(m, type, ecart.abs(), m.getDevise()));
        m.setStatut(EtapeMission.SOLDE_A_REGLER);
        Mission enregistree = missionRepo.save(m);
        validationRepo.save(new ValidationMission(enregistree, EtapeMission.REGULARISATION_DRH, Decision.APPROBATION, u,
                titulaire, texte(commentaire)));
        notificationService.aValider(enregistree);
        return enregistree;
    }

    /** Le DRH renvoie le décompte au RH MAKER pour correction (commentaire obligatoire). */
    @Transactional
    public Mission renvoyerDecompte(String idMission, EtapeMission etapeVue, Utilisateur u, Authentication auth,
                                    String commentaire, Integer titulaireId) {
        Mission m = decompteAValider(idMission, etapeVue);
        Utilisateur titulaire = verifierDroitDecompte(m, u, auth, titulaireId);
        String motif = texte(commentaire);
        if (motif == null) throw new IllegalArgumentException("Indiquez ce qui est à corriger dans le décompte.");
        m.setStatut(EtapeMission.PAYEE);
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, EtapeMission.REGULARISATION_DRH,
                Decision.RENVOI, u, titulaire, motif));
        notificationService.decision(enregistree, v);
        return enregistree;
    }

    // ── Annulation ───────────────────────────────────────────────────────────

    /**
     * Le RH MAKER annule une mission émise (motif obligatoire). Avance non payée → annulée ;
     * avance payée → reversement à enregistrer par la Finance. Le numéro d'OM reste attribué.
     */
    @Transactional
    public Mission annuler(String idMission, EtapeMission etapeVue, Utilisateur u, Authentication auth, String motif) {
        Mission m = verrouMission.verrouiller(idMission, etapeVue);
        if (m.getStatut() != EtapeMission.EMISE && m.getStatut() != EtapeMission.PAYEE) {
            throw new IllegalArgumentException("Seule une mission émise, avant le décompte de retour, peut être annulée.");
        }
        if (!peutAnnuler(m, u, auth)) {
            throw new AccessDeniedException("L'annulation est réservée aux RH (MAKER), hors leur propre mission.");
        }
        String raison = texte(motif);
        if (raison == null) throw new IllegalArgumentException("Le motif de l'annulation est obligatoire.");

        EtapeMission etape = m.getStatut();
        boolean reversement = false;
        for (PaiementMission p : paiementRepo.deLaMission(m.getId())) {
            if (p.getType() != Type.AVANCE) continue;
            if (p.estARegler()) {
                p.setStatut(PaiementMission.Statut.ANNULE);
                paiementRepo.saveAndFlush(p);
            } else if (p.getStatut() == PaiementMission.Statut.REGLE) {
                paiementRepo.save(new PaiementMission(m, Type.REVERSEMENT, p.getMontant(), p.getDevise()));
                reversement = true;
            }
        }
        m.setStatut(EtapeMission.ANNULEE);
        m.setMotifAnnulation(raison);
        m.setAnnulePar(u);
        m.setDateAnnulation(LocalDateTime.now());
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, etape, Decision.ANNULATION, u,
                raison + (reversement ? " — avance à reverser" : "")));
        notificationService.decision(enregistree, v);
        if (reversement) {
            notificationService.reversementARegler(enregistree);
        }
        return enregistree;
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Mission decompteAValider(String idMission, EtapeMission etapeVue) {
        Mission m = verrouMission.verrouiller(idMission, etapeVue);
        if (m.getStatut() != EtapeMission.REGULARISATION_DRH) {
            throw new IllegalArgumentException("Aucun décompte de retour en attente de validation.");
        }
        return m;
    }

    /** @return personne remplacée ; {@code null} si la décision est prise en son nom */
    private Utilisateur verifierDroitDecompte(Mission m, Utilisateur u, Authentication auth, Integer titulaireId) {
        DroitDecision droits = DroitsMission.calculer(m, u, auth, interimService, validationRepo);
        if (droits.autorise()) return droits.titulaireChoisi(titulaireId);
        throw new AccessDeniedException(droits.dejaDecide() ? DroitDecision.MESSAGE_DEJA_DECIDE
                : Habilitations.peutValider(auth, Habilitations.RH)
                    ? "Le décompte se valide par une autre personne que son auteur et que le missionnaire."
                    : "Seul le DRH (RH + CHECKER) valide le décompte de retour.");
    }

    private static String montant(PaiementMission p) {
        return String.format(java.util.Locale.FRANCE, "%,.2f", p.getMontant()) + " " + p.getDevise().getAcronyme();
    }

    private static String montantSigne(Mission m) {
        BigDecimal e = m.ecartRegularisation();
        return (e.signum() > 0 ? "+" : "") + String.format(java.util.Locale.FRANCE, "%,.2f", e) + " "
                + m.getDevise().getAcronyme() + (e.signum() > 0 ? " à verser" : " à reverser");
    }

    private static String texte(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
