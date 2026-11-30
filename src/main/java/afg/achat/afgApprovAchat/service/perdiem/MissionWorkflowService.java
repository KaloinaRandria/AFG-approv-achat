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
 * <ul>
 *   <li>À chaque étape : approuver ou refuser (commentaire obligatoire pour refuser).</li>
 *   <li>Le DRH peut aussi <b>renvoyer</b> la mission au RH MAKER (commentaire obligatoire) : elle
 *       revient en brouillon, le RH MAKER la corrige et la soumet de nouveau.</li>
 *   <li>Le contrôleur de gestion fixe l'imputation budgétaire (obligatoire pour approuver).</li>
 *   <li>La validation du S.G. émet l'ordre de mission : numéro NNN/AA de l'année, date de l'ordre,
 *       signataire.</li>
 *   <li>Quatre yeux : personne ne décide sur sa propre mission ; le DRH ne valide pas une mission
 *       qu'il a saisie (administrateur excepté).</li>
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

    // ── Droits ───────────────────────────────────────────────────────────────

    /** L'utilisateur a le rôle de l'étape où se trouve la mission (sans le contrôle des quatre yeux). */
    public static boolean aLeRoleDeLEtape(Mission m, Authentication auth) {
        if (m == null || !m.getStatut().estUneValidation()) return false;
        return Habilitations.estAdmin(auth) || Habilitations.aRole(auth, m.getStatut().getRoleRequis());
    }

    /** Approuver ou refuser à l'étape en cours : rôle de l'étape et quatre yeux. */
    public static boolean peutDecider(Mission m, Utilisateur u, Authentication auth) {
        return aLeRoleDeLEtape(m, auth)
                && Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire(), m.getSaisiPar());
    }

    /** Renvoyer au RH MAKER pour correction : le DRH seulement. */
    public static boolean peutRenvoyer(Mission m, Utilisateur u, Authentication auth) {
        return m != null && m.getStatut() == EtapeMission.VALIDATION_DRH && peutDecider(m, u, auth);
    }

    /** Statuts où l'utilisateur a une décision à prendre (liste « à traiter »). */
    public static List<EtapeMission> etapesATraiter(Authentication auth) {
        return java.util.Arrays.stream(EtapeMission.values())
                .filter(EtapeMission::estUneValidation)
                .filter(e -> Habilitations.estAdmin(auth) || Habilitations.aRole(auth, e.getRoleRequis()))
                .toList();
    }

    // ── Lecture ──────────────────────────────────────────────────────────────

    /** Missions qui attendent une décision de l'utilisateur, les plus anciennes soumissions d'abord. */
    public List<Mission> aTraiter(Utilisateur u, Authentication auth) {
        List<EtapeMission> etapes = etapesATraiter(auth);
        if (etapes.isEmpty()) return List.of();
        return missionRepo.findByStatuts(etapes).stream()
                .filter(m -> peutDecider(m, u, auth))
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
     */
    @Transactional
    public Mission approuver(int id, Utilisateur u, Authentication auth, String commentaire, Integer idCentreBudgetaire) {
        Mission m = mission(id);
        verifierDroit(m, u, auth);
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
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, etape, Decision.APPROBATION, u, texte(commentaire)));

        if (suivante.estUneValidation()) {
            notificationService.aValider(enregistree);
        } else {
            notificationService.decision(enregistree, v);
        }
        return enregistree;
    }

    /** Refuse la mission à l'étape en cours, avec un commentaire obligatoire. */
    @Transactional
    public Mission refuser(int id, Utilisateur u, Authentication auth, String commentaire) {
        Mission m = mission(id);
        verifierDroit(m, u, auth);
        String motif = motifObligatoire(commentaire, "Le motif du refus est obligatoire.");
        EtapeMission etape = m.getStatut();
        m.setStatut(EtapeMission.REFUSEE);
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, etape, Decision.REFUS, u, motif));
        notificationService.decision(enregistree, v);
        return enregistree;
    }

    /** Le DRH renvoie la mission au RH MAKER pour correction : retour en brouillon, commentaire obligatoire. */
    @Transactional
    public Mission renvoyer(int id, Utilisateur u, Authentication auth, String commentaire) {
        Mission m = mission(id);
        if (m.getStatut() != EtapeMission.VALIDATION_DRH) {
            throw new IllegalArgumentException("Seul le DRH renvoie une mission au RH pour correction.");
        }
        verifierDroit(m, u, auth);
        String motif = motifObligatoire(commentaire, "Indiquez ce qui est à corriger.");
        m.setStatut(EtapeMission.BROUILLON);
        m.setDateSoumission(null);
        Mission enregistree = missionRepo.save(m);
        ValidationMission v = validationRepo.save(new ValidationMission(enregistree, EtapeMission.VALIDATION_DRH,
                Decision.RENVOI, u, motif));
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

    private Mission mission(int id) {
        return missionRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Mission introuvable."));
    }

    private static void verifierDroit(Mission m, Utilisateur u, Authentication auth) {
        if (!m.getStatut().estUneValidation()) {
            throw new IllegalArgumentException("La mission n'attend pas de validation ("
                    + m.getStatut().getLibelle().toLowerCase() + ").");
        }
        if (!aLeRoleDeLEtape(m, auth)) {
            throw new AccessDeniedException("Cette étape est validée par : " + m.getStatut().getValideur() + ".");
        }
        if (!Habilitations.respecteQuatreYeux(auth, u, m.getMissionnaire(), m.getSaisiPar())) {
            throw new AccessDeniedException("Vous ne pouvez pas valider une mission que vous avez saisie ou dont vous êtes le missionnaire.");
        }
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
