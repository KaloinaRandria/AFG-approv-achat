package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.perdiem.BaremePerDiem;
import afg.achat.afgApprovAchat.model.perdiem.CategoriePersonnel;
import afg.achat.afgApprovAchat.model.perdiem.Civilite;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.repository.perdiem.ValidationMissionRepo;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.PosteCategoriePersonnel;
import afg.achat.afgApprovAchat.model.perdiem.ZoneMission;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.Transport;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.CentreBudgetaireRepo;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.PosteCategoriePersonnelRepo;
import afg.achat.afgApprovAchat.repository.util.TransportRepo;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.util.IdGenerator;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Missions (lot 2) : saisie du brouillon, calcul du per diem et soumission.
 *
 * <ul>
 *   <li>Seul un RH MAKER (ou l'administrateur) saisit les missions, pour n'importe quel collaborateur.
 *       La catégorie de personnel est proposée depuis le poste du missionnaire ; il peut la changer.
 *       Le missionnaire consulte ses missions, il ne les saisit pas.</li>
 *   <li>Seul l'auteur de la saisie modifie, soumet ou supprime le brouillon. La soumission envoie
 *       la mission au DRH (RH CHECKER) ; elle n'est plus modifiable ici. Circuit ensuite :
 *       DRH → contrôleur de gestion → S.G. (lot 3).</li>
 *   <li>Calcul : taux validé du barème pour la catégorie, la zone et la <b>date de départ</b> ;
 *       nombre de jours × taux journalier. Taux, devise et barème sont copiés sur la mission et
 *       figés à la soumission.</li>
 *   <li>Un brouillon peut être enregistré sans taux ; la soumission exige un per diem calculé,
 *       puisque le DRH valide le montant saisi par le RH MAKER.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class MissionService {

    private static final DateTimeFormatter JJ_MM_AAAA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Statuts qui ne bloquent pas la période du missionnaire. */
    private static final Set<EtapeMission> STATUTS_SANS_CHEVAUCHEMENT = EnumSet.of(EtapeMission.REFUSEE, EtapeMission.ANNULEE);

    private final MissionRepo missionRepo;
    private final BaremePerDiemService baremeService;
    private final ReferentielMissionService referentielService;
    private final PosteCategoriePersonnelRepo posteCategorieRepo;
    private final TransportRepo transportRepo;
    private final CentreBudgetaireRepo centreBudgetaireRepo;
    private final UtilisateurService utilisateurService;
    private final ValidationMissionRepo validationRepo;
    private final MissionNotificationService notificationService;
    private final IdGenerator idGenerator;
    private final VerrouMission verrouMission;

    /** Données saisies dans le formulaire ; les identifiants facultatifs peuvent être {@code null}. */
    public record Saisie(Integer idMissionnaire, Civilite civilite, Integer idCategorie,
                         String villeDepart, String destination, Integer idZone, String objet,
                         LocalDate dateDepartAller, LocalDate dateArriveeAller,
                         LocalDate dateDepartRetour, LocalDate dateArriveeRetour,
                         Integer idTransport, Integer idCentreBudgetaire) {
    }

    /**
     * Résultat d'un calcul : soit complet (barème, taux, devise, nombre de jours, montant), soit vide
     * avec la raison (catégorie absente, pas de taux validé…). Le nombre de jours est donné dès que
     * les dates le permettent.
     */
    public record Calcul(BaremePerDiem bareme, BigDecimal taux, Devise devise,
                         Integer nbJours, BigDecimal montant, String raison) {

        public boolean estComplet() {
            return montant != null;
        }

        static Calcul vide(Integer nbJours, String raison) {
            return new Calcul(null, null, null, nbJours, null, raison);
        }
    }

    // ── Droits ───────────────────────────────────────────────────────────────

    /** Saisir les missions (pour tout collaborateur) et choisir la catégorie : RH + MAKER, ou administrateur. */
    public static boolean peutSaisir(Authentication auth) {
        return Habilitations.peutCreer(auth, Habilitations.RH);
    }

    /** Modifier, soumettre ou supprimer : brouillon, l'utilisateur en est l'auteur et peut saisir les missions. */
    public static boolean peutModifier(Mission m, Utilisateur u, Authentication auth) {
        return m != null && m.estBrouillon() && peutSaisir(auth) && Habilitations.estAuteur(u, m.getSaisiPar());
    }

    /**
     * Consulter : missionnaire, auteur de la saisie ; une fois soumise, aussi les acteurs du circuit
     * (RH, contrôleur de gestion, S.G., D.G.) et l'administrateur.
     */
    public static boolean peutConsulter(Mission m, Utilisateur u, Authentication auth) {
        if (m == null) return false;
        if (Habilitations.estAuteur(u, m.getMissionnaire(), m.getSaisiPar())) return true;
        if (m.estBrouillon()) return false;
        if (peutVoirToutes(auth)
                || Habilitations.aRole(auth, EtapeMission.VALIDATION_CG.getRoleRequis())
                || EtapeMission.VALIDATION_SG.rolesPossibles().stream().anyMatch(r -> Habilitations.aRole(auth, r))) {
            return true;
        }
        // Finance : missions dont l'ordre est émis (paiements), y compris annulées (reversement)
        return MissionReglementService.peutConsulterPaiements(auth)
                && (m.getStatut().estApresEmission() || m.getNumeroOm() != null);
    }

    /** Liste de toutes les missions : rôle RH, administrateur, ou audit (lecture seule). */
    public static boolean peutVoirToutes(Authentication auth) {
        return Habilitations.estAdmin(auth) || Habilitations.aRole(auth, Habilitations.RH) || Habilitations.estAudit(auth);
    }

    // ── Lecture ──────────────────────────────────────────────────────────────

    public Mission mission(String id) {
        return missionRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Mission introuvable."));
    }

    /** Mission consultable par l'utilisateur. */
    public Mission consulter(String id, Utilisateur u, Authentication auth) {
        Mission m = mission(id);
        if (!peutConsulter(m, u, auth)) {
            throw new AccessDeniedException("Vous n'avez pas accès à cette mission.");
        }
        return m;
    }

    public Page<Mission> mesMissions(Utilisateur u, EtapeMission statut, Pageable pageable) {
        return missionRepo.findDe(u.getId(), statut, pageable);
    }

    public Page<Mission> toutes(Authentication auth, Utilisateur u, EtapeMission statut, Pageable pageable) {
        if (!peutVoirToutes(auth)) {
            throw new AccessDeniedException("La liste de toutes les missions est réservée aux RH et à l'audit.");
        }
        return missionRepo.findToutes(u.getId(), statut, pageable);
    }

    public List<Transport> transports() {
        return transportRepo.findAllOrdonnes();
    }

    public List<CentreBudgetaire> centresBudgetaires() {
        return centreBudgetaireRepo.findAll().stream()
                .sorted(java.util.Comparator.comparing(c -> c.getCodeCentre() == null ? "" : c.getCodeCentre()))
                .toList();
    }

    /** Catégorie active liée au poste du collaborateur ; {@code null} sans poste, sans lien ou si elle est désactivée. */
    public CategoriePersonnel categorieProposee(Utilisateur missionnaire) {
        if (missionnaire == null || missionnaire.getPoste() == null) return null;
        return posteCategorieRepo.findById(missionnaire.getPoste().getId())
                .map(PosteCategoriePersonnel::getCategorie)
                .filter(CategoriePersonnel::estActif)
                .orElse(null);
    }

    /** Fonction imprimée sur l'ordre de mission : libellé du poste, espaces superflus retirés. */
    public static String fonction(Utilisateur missionnaire) {
        if (missionnaire == null || missionnaire.getPoste() == null || missionnaire.getPoste().getPoste() == null) {
            return null;
        }
        String f = missionnaire.getPoste().getPoste().trim().replaceAll("\\s+", " ");
        return f.isEmpty() ? null : f;
    }

    // ── Calcul ───────────────────────────────────────────────────────────────

    /** Per diem d'une mission : taux applicable à la date de départ, nombre de jours, montant. */
    public Calcul calculer(CategoriePersonnel categorie, ZoneMission zone, LocalDate depart, LocalDate arriveeRetour) {
        Integer nbJours = CalculPerDiem.nbJours(depart, arriveeRetour);
        if (categorie == null) {
            return Calcul.vide(nbJours, "Catégorie de personnel non renseignée : la choisir, ou la relier au poste "
                    + "(Missions et per diem › Catégories et zones).");
        }
        if (zone == null || depart == null) {
            return Calcul.vide(nbJours, "Zone et date de départ nécessaires au calcul.");
        }
        if (nbJours == null) {
            return Calcul.vide(null, "Dates de mission incomplètes ou incohérentes.");
        }
        Optional<BaremePerDiem> taux = baremeService.tauxApplicable(categorie.getId(), zone.getId(), depart);
        if (taux.isEmpty()) {
            return Calcul.vide(nbJours, "Aucun taux validé au barème pour " + categorie.getLibelle() + " / "
                    + zone.getLibelle() + " au " + depart.format(JJ_MM_AAAA) + ".");
        }
        BaremePerDiem b = taux.get();
        return new Calcul(b, b.getMontant(), b.getDevise(), nbJours, CalculPerDiem.montant(nbJours, b.getMontant()), null);
    }

    /** Aperçu du calcul pendant la saisie (écran), sans rien enregistrer. */
    public Calcul apercu(Integer idMissionnaire, Integer idCategorie, Integer idZone,
                         LocalDate depart, LocalDate arriveeRetour, Utilisateur u, Authentication auth) {
        verifierDroitDeSaisie(auth);
        Utilisateur missionnaire = idMissionnaire == null ? null : utilisateurService.getUtilisateurById(idMissionnaire);
        CategoriePersonnel categorie = idCategorie != null
                ? referentielService.categorie(idCategorie) : categorieProposee(missionnaire);
        ZoneMission zone = idZone == null ? null : referentielService.zone(idZone);
        return calculer(categorie, zone, depart, arriveeRetour);
    }

    /** Contre-valeur indicative du montant en euro / franc CFA (missions à l'étranger). */
    public Optional<String> contreValeur(BigDecimal montant, Devise devise) {
        return baremeService.contreValeur(montant, devise);
    }

    /** Message d'alerte si le départ laisse moins de 3 jours ouvrés aux validations (non bloquant). */
    public static String alerteDelai(Mission m, LocalDate aujourdhui) {
        if (m == null || !m.estBrouillon() || m.getDateDepartAller() == null) return null;
        if (!CalculPerDiem.delaiCourt(aujourdhui, m.getDateDepartAller())) return null;
        return "Départ dans moins de " + CalculPerDiem.DELAI_CONSEILLE_JOURS_OUVRES
                + " jours ouvrés : le circuit de validation risque de ne pas aboutir à temps.";
    }

    // ── Brouillon ────────────────────────────────────────────────────────────

    /**
     * Crée ({@code id} nul) ou modifie un brouillon. Fonction recopiée du poste et calcul refait à chaque enregistrement.
     *
     * @throws AccessDeniedException    pas RH MAKER (ni administrateur) ; modification d'un brouillon dont on
     *                                  n'est pas l'auteur
     * @throws IllegalArgumentException saisie incomplète, dates incohérentes ou chevauchement
     */
    @Transactional
    public Mission enregistrerBrouillon(String id, Saisie s, Utilisateur u, Authentication auth) {
        verifierDroitDeSaisie(auth);
        Mission m;
        if (id == null || id.isBlank()) {
            m = new Mission();
            m.setId(idGenerator);
            m.setSaisiPar(u);
            m.setStatut(EtapeMission.BROUILLON);
            m.setDateCreation(LocalDateTime.now());
        } else {
            m = verrouMission.verrouiller(id, null);   // brouillon exigé ci-dessous
            verifierModifiable(m, u);
        }

        Utilisateur missionnaire = lireMissionnaire(s.idMissionnaire());
        CategoriePersonnel categorie;
        if (s.idCategorie() != null) {
            categorie = referentielService.categorie(s.idCategorie());
            if (!categorie.estActif()) {
                throw new IllegalArgumentException("La catégorie « " + categorie.getLibelle() + " » est désactivée.");
            }
        } else {
            categorie = categorieProposee(missionnaire);
        }

        ZoneMission zone = s.idZone() == null ? null : referentielService.zone(s.idZone());
        if (zone != null && !zone.estActif() && (m.getZone() == null || !m.getZone().getId().equals(zone.getId()))) {
            throw new IllegalArgumentException("La zone « " + zone.getLibelle() + " » est désactivée.");
        }
        Transport transport = s.idTransport() == null ? null : transportRepo.findById(s.idTransport())
                .orElseThrow(() -> new IllegalArgumentException("Mode de transport introuvable."));
        CentreBudgetaire centre = s.idCentreBudgetaire() == null ? null : centreBudgetaireRepo.findById(s.idCentreBudgetaire())
                .orElseThrow(() -> new IllegalArgumentException("Centre budgétaire introuvable."));

        m.setMissionnaire(missionnaire);
        m.setCivilite(s.civilite());
        m.setFonctionMissionnaire(fonction(missionnaire));
        m.setCategorie(categorie);
        m.setVilleDepart(texte(s.villeDepart()) != null ? texte(s.villeDepart()) : Mission.VILLE_DEPART_PAR_DEFAUT);
        m.setDestination(texte(s.destination()));
        m.setZone(zone);
        m.setObjet(texte(s.objet()));
        m.setDateDepartAller(s.dateDepartAller());
        m.setDateArriveeAller(s.dateArriveeAller());
        m.setDateDepartRetour(s.dateDepartRetour());
        m.setDateArriveeRetour(s.dateArriveeRetour());
        m.setTransport(transport);
        m.setCentreBudgetaire(centre);

        verifierSaisie(m);
        verifierChevauchement(m);
        appliquer(m, calculer(categorie, zone, m.getDateDepartAller(), m.getDateArriveeRetour()));
        return missionRepo.save(m);
    }

    /**
     * L'auteur (RH MAKER) soumet son brouillon au DRH : contrôles refaits, calcul refait avec le
     * barème du jour et figé, statut {@link EtapeMission#VALIDATION_DRH}.
     *
     * @throws IllegalArgumentException per diem non calculé (catégorie absente ou pas de taux validé)
     */
    @Transactional
    public Mission soumettre(String id, Utilisateur u, Authentication auth) {
        verifierDroitDeSaisie(auth);
        Mission m = verrouMission.verrouiller(id, null);   // brouillon exigé ci-dessous
        verifierModifiable(m, u);
        verifierSaisie(m);
        verifierChevauchement(m);
        m.setFonctionMissionnaire(fonction(m.getMissionnaire()));
        if (m.getCategorie() == null) {
            m.setCategorie(categorieProposee(m.getMissionnaire()));
        }
        Calcul calcul = calculer(m.getCategorie(), m.getZone(), m.getDateDepartAller(), m.getDateArriveeRetour());
        if (!calcul.estComplet()) {
            throw new IllegalArgumentException("Soumission impossible, per diem non calculé : " + calcul.raison());
        }
        appliquer(m, calcul);
        m.setStatut(EtapeMission.VALIDATION_DRH);
        m.setDateSoumission(LocalDateTime.now());
        Mission enregistree = missionRepo.save(m);
        validationRepo.save(new ValidationMission(enregistree, EtapeMission.BROUILLON,
                ValidationMission.Decision.SOUMISSION, u, null));
        notificationService.aValider(enregistree);
        return enregistree;
    }

    /** L'auteur supprime son brouillon (suppression réelle : un brouillon n'a ni numéro ni historique). */
    @Transactional
    public void supprimer(String id, Utilisateur u, Authentication auth) {
        verifierDroitDeSaisie(auth);
        Mission m = verrouMission.verrouiller(id, null);   // brouillon exigé ci-dessous
        verifierModifiable(m, u);
        missionRepo.delete(m);
    }

    // ── Lien poste → catégorie (RH MAKER) ────────────────────────────────────

    /** Catégorie liée à chaque poste (clé : identifiant du poste). */
    public Map<Integer, CategoriePersonnel> categoriesDesPostes() {
        Map<Integer, CategoriePersonnel> m = new HashMap<>();
        for (PosteCategoriePersonnel pc : posteCategorieRepo.findAll()) {
            m.put(pc.getIdPoste(), pc.getCategorie());
        }
        return m;
    }

    /** Le RH MAKER relie un poste à une catégorie, ou retire le lien ({@code idCategorie} nul). */
    @Transactional
    public void definirCategoriePoste(Authentication auth, int idPoste, Integer idCategorie) {
        if (!ReferentielMissionService.peutGerer(auth)) {
            throw new AccessDeniedException("Réservé aux RH (MAKER) et à l'administrateur.");
        }
        if (idCategorie == null) {
            posteCategorieRepo.deleteById(idPoste);
            return;
        }
        CategoriePersonnel c = referentielService.categorie(idCategorie);
        if (!c.estActif()) {
            throw new IllegalArgumentException("La catégorie « " + c.getLibelle() + " » est désactivée.");
        }
        posteCategorieRepo.save(new PosteCategoriePersonnel(idPoste, c));
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static void verifierModifiable(Mission m, Utilisateur u) {
        if (!m.estBrouillon()) {
            throw new IllegalArgumentException("La mission est " + m.getStatut().getLibelle().toLowerCase()
                    + " : elle n'est plus modifiable.");
        }
        if (!Habilitations.estAuteur(u, m.getSaisiPar())) {
            throw new AccessDeniedException("Seul l'auteur du brouillon peut le modifier, le soumettre ou le supprimer.");
        }
    }

    private static void verifierDroitDeSaisie(Authentication auth) {
        if (!peutSaisir(auth)) {
            throw new AccessDeniedException("Seuls les RH (MAKER) saisissent les missions.");
        }
    }

    private Utilisateur lireMissionnaire(Integer idMissionnaire) {
        if (idMissionnaire == null) {
            throw new IllegalArgumentException("Le missionnaire est obligatoire.");
        }
        Utilisateur missionnaire = utilisateurService.getUtilisateurById(idMissionnaire);
        if (missionnaire == null) {
            throw new IllegalArgumentException("Missionnaire introuvable.");
        }
        return missionnaire;
    }

    /** Champs obligatoires et ordre des dates (aussi garanti par la contrainte ck_mission_dates). */
    static void verifierSaisie(Mission m) {
        if (m.getMissionnaire() == null) throw new IllegalArgumentException("Le missionnaire est obligatoire.");
        if (m.getCivilite() == null) throw new IllegalArgumentException("La civilité (Madame / Monsieur) est obligatoire.");
        if (m.getDestination() == null) throw new IllegalArgumentException("La destination est obligatoire.");
        if (m.getDestination().length() > 255) throw new IllegalArgumentException("La destination ne doit pas dépasser 255 caractères.");
        if (m.getVilleDepart() != null && m.getVilleDepart().length() > 100) {
            throw new IllegalArgumentException("La ville de départ ne doit pas dépasser 100 caractères.");
        }
        if (m.getZone() == null) throw new IllegalArgumentException("La zone est obligatoire.");
        if (m.getObjet() == null) throw new IllegalArgumentException("L'objet de la mission est obligatoire.");
        if (m.getDateDepartAller() == null || m.getDateArriveeAller() == null
                || m.getDateDepartRetour() == null || m.getDateArriveeRetour() == null) {
            throw new IllegalArgumentException("Les quatre dates (départ et arrivée, aller et retour) sont obligatoires.");
        }
        if (m.getDateArriveeAller().isBefore(m.getDateDepartAller())) {
            throw new IllegalArgumentException("L'arrivée à l'aller ne peut pas précéder le départ.");
        }
        if (m.getDateDepartRetour().isBefore(m.getDateArriveeAller())) {
            throw new IllegalArgumentException("Le départ du retour ne peut pas précéder l'arrivée à l'aller.");
        }
        if (m.getDateArriveeRetour().isBefore(m.getDateDepartRetour())) {
            throw new IllegalArgumentException("L'arrivée du retour ne peut pas précéder son départ.");
        }
        if (m.getTransport() == null) throw new IllegalArgumentException("Le mode de transport est obligatoire.");
    }

    /** Aucune autre mission du missionnaire (hors refusées / annulées) sur la même période. */
    private void verifierChevauchement(Mission m) {
        List<Mission> autres = missionRepo.findChevauchements(m.getMissionnaire().getId(), m.getId(),
                m.getDateDepartAller(), m.getDateArriveeRetour(), STATUTS_SANS_CHEVAUCHEMENT);
        if (!autres.isEmpty()) {
            Mission a = autres.get(0);
            throw new IllegalArgumentException("Le missionnaire a déjà une mission du "
                    + a.getDateDepartAller().format(JJ_MM_AAAA) + " au " + a.getDateArriveeRetour().format(JJ_MM_AAAA)
                    + " (" + a.getDestination() + ", " + a.getStatut().getLibelle().toLowerCase()
                    + ") : les périodes se chevauchent.");
        }
    }

    /** Copie le calcul sur la mission (vidé si le calcul est incomplet). */
    static void appliquer(Mission m, Calcul c) {
        m.setBareme(c.bareme());
        m.setTauxJournalier(c.taux());
        m.setDevise(c.devise());
        m.setNbJours(c.nbJours());
        m.setMontantPerDiem(c.montant());
    }

    private static String texte(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
