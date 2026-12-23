package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.perdiem.CompteurOrdreMission;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.CentreBudgetaireRepo;
import afg.achat.afgApprovAchat.repository.perdiem.CompteurOrdreMissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.ValidationMissionRepo;
import afg.achat.afgApprovAchat.service.interim.DroitDecision;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Circuit de validation d'une mission soumise par le RH MAKER (docs/plan-per-diem.md §4) :
 *
 * <pre>
 * VALIDATION_DRH (RH + CHECKER) ─▶ VALIDATION_CG (CONTROLEUR) ─▶ VALIDATION_SG (SG) ─▶ EMISE
 * </pre>
 *
 * <p>Mission du S.G. : l'étape VALIDATION_SG est tenue par le D.G. (rôle DG), le S.G. n'y agit pas.</p>
 *
 * <ul>
 *   <li>À chaque étape : approuver ou refuser (commentaire obligatoire pour refuser).</li>
 *   <li>Le DRH peut aussi <b>renvoyer</b> la mission au RH MAKER (commentaire obligatoire) : elle
 *       revient en brouillon, le RH MAKER la corrige et la soumet de nouveau.</li>
 *   <li>Le contrôleur de gestion fixe l'imputation budgétaire (obligatoire pour approuver).</li>
 *   <li>La validation du S.G. émet l'ordre de mission : numéro NNN/AA de l'année, date de l'ordre,
 *       signataire.</li>
 *   <li>Quatre yeux : personne ne décide sur sa propre mission ; le DRH ne valide pas une mission
 *       qu'il a saisie (administrateur excepté).</li>
 *   <li>Décisions simultanées : mission verrouillée et relue avant tout contrôle, décision refusée si
 *       elle n'est plus à l'étape vue par le valideur ({@link VerrouMission}).</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class MissionWorkflowService {

    private final MissionRepo missionRepo;
    private final ValidationMissionRepo validationRepo;
    private final CompteurOrdreMissionRepo compteurRepo;
    private final CentreBudgetaireRepo centreBudgetaireRepo;
    private final MissionNotificationService notificationService;
    private final MissionReglementService reglementService;
    private final VerrouMission verrouMission;
    private final InterimService interimService;

    // ── Droits ───────────────────────────────────────────────────────────────

    /** L'utilisateur a le rôle de l'étape où se trouve la mission (sans le contrôle des quatre yeux). */
    public static boolean aLeRoleDeLEtape(Mission m, Authentication auth) {
        if (m == null || !m.getStatut().estUneValidation()) return false;
        return Habilitations.estAdmin(auth) || Habilitations.aRole(auth, m.roleRequis());
    }

    /** Approuver ou refuser en son nom à l'étape en cours : rôle de l'étape et quatre yeux. */
    public static boolean peutDecider(Mission m, Utilisateur u, Authentication auth) {
        return aLeRoleDeLEtape(m, auth)
                && Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire(), m.getSaisiPar());
    }

    /** Droit de décider à l'étape actuelle (validation ou décompte de retour), en son nom ou par intérim. */
    public DroitDecision droits(Mission m, Utilisateur u, Authentication auth) {
        return DroitsMission.calculer(m, u, auth, interimService, validationRepo);
    }

    /** Étapes que l'utilisateur tient aujourd'hui à la place d'une personne absente. */
    private List<EtapeMission> etapesParInterim(Utilisateur u, Authentication auth) {
        if (Habilitations.estAudit(auth)) return List.of();
        List<Utilisateur> titulaires = interimService.titulairesRemplacesPar(u);
        return java.util.Arrays.stream(EtapeMission.values())
                .filter(EtapeMission::seTransmetParInterim)
                .filter(e -> titulaires.stream().anyMatch(t -> e.rolesPossibles().stream()
                        .anyMatch(r -> Habilitations.compteARole(t, r))))
                .toList();
    }

    /** Lecture par intérim : mission qui attend une personne remplacée, ou que l'intérimaire a décidée. */
    public boolean consulteParInterim(Mission m, Utilisateur u, Authentication auth) {
        if (m == null || m.estBrouillon() || Habilitations.estAudit(auth)) return false;
        return m.getStatut().seTransmetParInterim() && interimService.titulairesRemplacesPar(u).stream()
                    .anyMatch(t -> Habilitations.compteARole(t, m.roleRequis()))
                || historique(m).stream()
                    .anyMatch(v -> v.getTitulaire() != null && Habilitations.estLaMemePersonne(v.getActeur(), u));
    }

    /**
     * Missions à décider par intérim.
     *
     * @param titulaire seulement au nom de cette personne ; {@code null} : de toutes celles remplacées
     */
    public List<Mission> aDeciderParInterim(Utilisateur u, Authentication auth, Utilisateur titulaire) {
        List<EtapeMission> etapes = etapesParInterim(u, auth);
        return etapes.isEmpty() ? List.of() : missionRepo.findByStatuts(etapes).stream()
                .filter(m -> droits(m, u, auth).parInterimDe(titulaire)).toList();
    }

    /** {@link #etapesATraiter(Authentication)}, avec les étapes tenues par intérim. */
    public List<EtapeMission> etapesATraiter(Utilisateur u, Authentication auth) {
        java.util.Set<EtapeMission> etapes = new java.util.LinkedHashSet<>(etapesATraiter(auth));
        etapes.addAll(etapesParInterim(u, auth));
        return List.copyOf(etapes);
    }

    /**
     * Statuts où l'utilisateur peut avoir une action à faire (liste « à traiter ») : validations de
     * l'ordre de mission, paiements (Finance), décompte de retour (RH MAKER) et sa validation (DRH).
     */
    public static List<EtapeMission> etapesATraiter(Authentication auth) {
        List<EtapeMission> etapes = new java.util.ArrayList<>(java.util.Arrays.stream(EtapeMission.values())
                .filter(EtapeMission::attendUneAction)
                .filter(e -> Habilitations.estAdmin(auth)
                        || e.rolesPossibles().stream().anyMatch(r -> Habilitations.aRole(auth, r)))
                .toList());
        // Reversement d'une mission annulée après le paiement de l'avance : Finance
        if (MissionReglementService.estFinance(auth)) etapes.add(EtapeMission.ANNULEE);
        return etapes;
    }

    /** L'utilisateur a une action à faire sur la mission à son étape actuelle. */
    public boolean peutAgir(Mission m, Utilisateur u, Authentication auth, LocalDate aujourdhui) {
        return switch (m.getStatut()) {
            case VALIDATION_DRH, VALIDATION_CG, VALIDATION_SG, REGULARISATION_DRH -> droits(m, u, auth).autorise();
            case EMISE, SOLDE_A_REGLER -> MissionReglementService.peutRegler(m, u, auth);
            case ANNULEE -> MissionReglementService.peutRegler(m, u, auth) && reglementService.paiementEnAttente(m).isPresent();
            case PAYEE -> MissionReglementService.peutRegulariser(m, u, auth, aujourdhui);
            default -> false;
        };
    }

    // ── Lecture ──────────────────────────────────────────────────────────────

    /** Missions qui attendent une action de l'utilisateur, les plus anciennes soumissions d'abord. */
    public List<Mission> aTraiter(Utilisateur u, Authentication auth) {
        List<EtapeMission> etapes = etapesATraiter(u, auth);
        if (etapes.isEmpty()) return List.of();
        LocalDate aujourdhui = LocalDate.now();
        return missionRepo.findByStatuts(etapes).stream()
                .filter(m -> peutAgir(m, u, auth, aujourdhui))
                .toList();
    }

    public List<ValidationMission> historique(Mission m) {
        return validationRepo.historique(m.getId());
    }

    // ── Décisions ────────────────────────────────────────────────────────────

    /**
     * Approuve la mission à l'étape en cours ; elle passe à l'étape suivante.
     * Contrôleur de gestion : imputation budgétaire obligatoire ({@code idCentreBudgetaire} ou celle déjà saisie).
     * S.G. : émission de l'ordre de mission (numéro, date, signataire).
     *
     * @param titulaireId personne remplacée, si l'utilisateur décide par intérim
     */
    @Transactional
    public Mission approuver(String id, EtapeMission etapeVue, Utilisateur u, Authentication auth, String commentaire,
                             Integer idCentreBudgetaire, Integer titulaireId) {
        Mission m = verrouMission.verrouiller(id, etapeVue);
        Utilisateur titulaire = verifierDroit(m, u, auth, titulaireId);
        EtapeMission etape = m.getStatut();

        if (etape == EtapeMission.VALIDATION_CG) {
            if (idCentreBudgetaire != null) {
                CentreBudgetaire c = centreBudgetaireRepo.findById(idCentreBudgetaire)
                        .orElseThrow(() -> new IllegalArgumentException("Centre budgétaire introuvable."));
                m.setCentreBudgetaire(c);
            }
            if (m.getCentreBudgetaire() == null) {
                throw new IllegalArgumentException("L'imputation budgétaire est obligatoire pour approuver.");
            }
        }

        EtapeMission suivante = etape.suivante();
        if (suivante == EtapeMission.EMISE) {
            emettre(m, u);
        }
        m.setStatut(suivante);
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, etape, Decision.APPROBATION, u,
                titulaire, texte(commentaire)));

        if (suivante == EtapeMission.EMISE) {
            // Avance du per diem (100 %) à payer par la Finance ; missionnaire et RH prévenus de l'émission
            reglementService.creerAvance(enregistree);
            notificationService.decision(enregistree, v);
        }
        notificationService.aValider(enregistree);
        return enregistree;
    }

    /** Refuse la mission à l'étape en cours, avec un commentaire obligatoire. */
    @Transactional
    public Mission refuser(String id, EtapeMission etapeVue, Utilisateur u, Authentication auth, String commentaire,
                           Integer titulaireId) {
        Mission m = verrouMission.verrouiller(id, etapeVue);
        Utilisateur titulaire = verifierDroit(m, u, auth, titulaireId);
        String motif = motifObligatoire(commentaire, "Le motif du refus est obligatoire.");
        EtapeMission etape = m.getStatut();
        m.setStatut(EtapeMission.REFUSEE);
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, etape, Decision.REFUS, u, titulaire, motif));
        notificationService.decision(enregistree, v);
        return enregistree;
    }

    /** Le DRH renvoie la mission au RH MAKER pour correction : retour en brouillon, commentaire obligatoire. */
    @Transactional
    public Mission renvoyer(String id, EtapeMission etapeVue, Utilisateur u, Authentication auth, String commentaire,
                            Integer titulaireId) {
        Mission m = verrouMission.verrouiller(id, etapeVue);
        if (m.getStatut() != EtapeMission.VALIDATION_DRH) {
            throw new IllegalArgumentException("Seul le DRH renvoie une mission au RH pour correction.");
        }
        Utilisateur titulaire = verifierDroit(m, u, auth, titulaireId);
        String motif = motifObligatoire(commentaire, "Indiquez ce qui est à corriger.");
        m.setStatut(EtapeMission.BROUILLON);
        m.setDateSoumission(null);
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, EtapeMission.VALIDATION_DRH,
                Decision.RENVOI, u, titulaire, motif));
        notificationService.decision(enregistree, v);
        return enregistree;
    }

    // ── Ordre de mission ─────────────────────────────────────────────────────

    /** Numéro suivant de l'année (compteur verrouillé), date de l'ordre et signataire. */
    private void emettre(Mission m, Utilisateur signataire) {
        LocalDate aujourdhui = LocalDate.now();
        int annee = aujourdhui.getYear();
        compteurRepo.creerSiAbsent(annee);
        CompteurOrdreMission compteur = compteurRepo.verrouiller(annee)
                .orElseThrow(() -> new IllegalStateException("Compteur des ordres de mission introuvable pour " + annee));
        int sequence = compteur.getDernierNumero() + 1;
        compteur.setDernierNumero(sequence);
        compteurRepo.save(compteur);

        m.setAnneeOm(annee);
        m.setSequenceOm(sequence);
        m.setNumeroOm(Mission.formaterNumero(sequence, annee));
        m.setDateOrdre(aujourdhui);
        m.setSignataire(signataire);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /** @return personne remplacée ; {@code null} si la décision est prise en son nom */
    private Utilisateur verifierDroit(Mission m, Utilisateur u, Authentication auth, Integer titulaireId) {
        if (!m.getStatut().estUneValidation()) {
            throw new IllegalArgumentException("La mission n'attend pas de validation ("
                    + m.getStatut().getLibelle().toLowerCase() + ").");
        }
        DroitDecision droits = droits(m, u, auth);
        if (droits.autorise()) return droits.titulaireChoisi(titulaireId);
        if (droits.dejaDecide()) throw new AccessDeniedException(DroitDecision.MESSAGE_DEJA_DECIDE);
        if (!aLeRoleDeLEtape(m, auth)) {
            throw new AccessDeniedException("Cette étape est validée par : " + m.valideur() + ".");
        }
        throw new AccessDeniedException("Vous ne pouvez pas valider une mission que vous avez saisie ou dont vous êtes le missionnaire.");
    }

    private static String motifObligatoire(String commentaire, String message) {
        String t = texte(commentaire);
        if (t == null) throw new IllegalArgumentException(message);
        return t;
    }

    private static String texte(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
