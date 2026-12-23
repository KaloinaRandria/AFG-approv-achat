package afg.achat.afgApprovAchat.service;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.EtapeWorkflow;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonCommande.BonCommandeMereRepo;
import afg.achat.afgApprovAchat.repository.demande.DemandeMereRepo;
import afg.achat.afgApprovAchat.repository.demande.ValidationDemandeRepo;
import afg.achat.afgApprovAchat.service.bonCommande.BesoinAchatService;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeService;
import afg.achat.afgApprovAchat.service.perdiem.MissionWorkflowService;
import afg.achat.afgApprovAchat.service.securite.DomaineSortie;
import afg.achat.afgApprovAchat.service.stock.StockAlerteService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import afg.achat.afgApprovAchat.service.workflow.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Contenu du tableau de bord autre que les statistiques de demandes :
 * <ul>
 *   <li>« À traiter » : ce qui attend une action de l'utilisateur connecté, selon ses rôles ;</li>
 *   <li>« Mes demandes » : ses dernières demandes et ses refus récents ;</li>
 *   <li>indicateurs d'achats (montants, fournisseurs, réception, stock, délais par étape).</li>
 * </ul>
 * Chaque compteur est une requête d'agrégat (aucune liste chargée en mémoire) et applique
 * les mêmes règles d'accès que la page vers laquelle il mène.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TableauDeBordService {

    /** Au-delà, un élément en attente est signalé comme en retard. */
    public static final int JOURS_AVANT_RETARD = 3;

    /** Un article en stock sans aucune sortie depuis ce nombre de jours est dormant. */
    public static final int JOURS_DORMANT = 180;

    private final afg.achat.afgApprovAchat.repository.stock.LotStockRepo lotStockRepo;
    private final afg.achat.afgApprovAchat.repository.demande.DemandeFilleRepo demandeFilleRepo;
    private final DemandeMereRepo demandeMereRepo;
    private final ValidationDemandeRepo validationDemandeRepo;
    private final BonCommandeMereRepo bonCommandeMereRepo;
    private final BesoinAchatService besoinAchatService;
    private final StockAlerteService stockAlerteService;
    private final UtilisateurService utilisateurService;
    private final SortieAFaireService sortieAFaireService;
    private final afg.achat.afgApprovAchat.service.utilisateur.DemandeCompteService demandeCompteService;
    private final MissionWorkflowService missionWorkflowService;
    private final afg.achat.afgApprovAchat.service.bonCommande.BonCommandeManuelService bonCommandeManuelService;
    private final afg.achat.afgApprovAchat.service.stock.InventaireService inventaireService;
    private final afg.achat.afgApprovAchat.service.interim.InterimService interimService;
    private final afg.achat.afgApprovAchat.service.interim.DemandesInterimService demandesInterimService;

    // ════════════════════════════════════════════════════════════════════════
    // 1. À traiter
    // ════════════════════════════════════════════════════════════════════════

    /**
     * Un élément à traiter.
     *
     * @param joursAttente ancienneté du plus ancien élément, en jours ({@code null} si sans objet)
     * @param urgent       à mettre en évidence (attente longue, livraison en retard, bon rejeté…)
     */
    public record Action(String titre, String detail, String icone, long nombre,
                         Long joursAttente, boolean urgent, String url) {
    }

    public List<Action> actions(Utilisateur current, Authentication auth) {
        List<Action> actions = new ArrayList<>();
        LocalDateTime maintenant = LocalDateTime.now();
        boolean admin = role(auth, "ADMIN");
        boolean mg = role(auth, "MOYENS_GENERAUX");

        // ── Demandes : N+1 et validateur assigné ──
        Set<Integer> collaborateurs = new HashSet<>(utilisateurService.getIdsUtilisateurVisible(current.getId()));
        collaborateurs.remove(current.getId());
        collaborateurs.addAll(utilisateurService.getIdsUtilisateursAValider(current.getId()));
        if (!collaborateurs.isEmpty()) {
            Object[] r = premiere(demandeMereRepo.compterStatutPourDemandeurs(StatutDemande.CREE, collaborateurs));
            ajouterSiNonVide(actions, "Demandes de vos collaborateurs", "À valider en tant que N+1 ou validateur",
                    "fa-user-clock", nombre(r[0]), jours(r[1], maintenant), "/demande/list?statut=" + StatutDemande.CREE);
        }

        // ── Demandes : étapes décidées par un rôle (M.G., Contrôle, D.F.C., S.G., CODEP) ──
        Map<Integer, EtapeWorkflow> etapesDuRole = new LinkedHashMap<>();
        for (EtapeWorkflow e : EtapeWorkflow.values()) {
            if (e.getRoleValidateur() != null && role(auth, e.getRoleValidateur())) {
                etapesDuRole.put(e.getStatut(), e);
            }
        }
        if (!etapesDuRole.isEmpty()) {
            for (Object[] r : demandeMereRepo.compterParStatut(etapesDuRole.keySet())) {
                EtapeWorkflow e = etapesDuRole.get(((Number) r[0]).intValue());
                boolean codep = e == EtapeWorkflow.DECISION_CODEP;
                ajouterSiNonVide(actions,
                        codep ? "Décisions CODEP à enregistrer" : "Demandes à valider",
                        e.getLibelleAttente(),
                        codep ? "fa-landmark" : "fa-clipboard-check",
                        nombre(r[1]), jours(r[2], maintenant), "/demande/list?statut=" + e.getStatut());
            }
        }

        // ── Demandes : à la place d'un titulaire absent (l'audit ne remplace personne) ──
        if (!afg.achat.afgApprovAchat.service.securite.Habilitations.estAudit(auth)) {
            var parInterim = demandesInterimService.enAttentePour(current, 1);
            ajouterSiNonVide(actions, "Demandes à valider par intérim", "En remplacement d'une personne absente",
                    "fa-user-friends", parInterim.getTotalElements(),
                    jours(parInterim.stream().map(DemandeMere::getDateDemande).findFirst().orElse(null), maintenant),
                    "/demande/list?scope=INTERIM");

            var bons = bonCommandeManuelService.aDeciderParInterim(current, auth, null);
            ajouterSiNonVide(actions, "Bons de commande à valider par intérim", "En remplacement d'une personne absente",
                    "fa-user-friends", bons.size(),
                    jours(bons.isEmpty() ? null : bons.get(0).getDateSoumission(), maintenant), "/bon-commande/list?aValider=true");

            var inventaires = inventaireService.aDeciderParInterim(current, auth, null);
            ajouterSiNonVide(actions, "Inventaires à valider par intérim", "En remplacement d'une personne absente",
                    "fa-user-friends", inventaires.size(),
                    jours(inventaires.isEmpty() ? null : inventaires.get(0).getDateSoumission(), maintenant),
                    "/stock/inventaires?statut=SOUMIS");
        }

        // ── Comptes utilisateurs à valider (IT + CHECKER, hors ses propres demandes) ──
        if (afg.achat.afgApprovAchat.service.securite.Habilitations.peutValider(auth,
                afg.achat.afgApprovAchat.service.securite.Habilitations.IT)) {
            Object[] r = demandeCompteService.aValiderPar(current);
            ajouterSiNonVide(actions, "Demandes de compte à valider", "Créations et modifications d'utilisateurs",
                    "fa-user-check", nombre(r[0]), jours(r[1], maintenant), "/user/demandes");

            var interims = interimService.aDeciderPar(current, auth);
            ajouterSiNonVide(actions, "Intérims à valider", "Remplacements déclarés pour les validations",
                    "fa-user-friends", interims.size(),
                    jours(interims.stream().map(afg.achat.afgApprovAchat.model.interim.Interim::getDateSaisie)
                            .min(Comparator.naturalOrder()).orElse(null), maintenant), "/interim/gestion");
        }

        // ── Bons de commande à valider (MOYENS_GENERAUX + CHECKER, SG) ──
        // Mêmes bons que la liste : ni ceux qu'il a créés ou soumis, ni ceux dont il a déjà décidé par intérim
        if (admin || Arrays.stream(BonCommandeMere.EtapeValidation.values()).anyMatch(e -> role(auth, e.getRole()))) {
            var bons = bonCommandeManuelService.aDecider(current, auth).stream()
                    .filter(bc -> bonCommandeManuelService.droits(bc, current, auth).enSonNom()).toList();
            LocalDateTime plusAncien = bons.stream()
                    .map(bc -> bc.getDateSoumission() != null ? bc.getDateSoumission() : bc.getDateCreation())
                    .min(Comparator.naturalOrder()).orElse(null);
            ajouterSiNonVide(actions, "Bons de commande à valider", "En attente de votre validation",
                    "fa-file-signature", bons.size(), jours(plusAncien, maintenant), "/bon-commande/list?aValider=true");
        }

        // ── Achats (création des bons de commande) ──
        if (admin || mg) {
            long lignes = besoinAchatService.lignesEnAttente(
                    new BesoinAchatService.Recherche(null, null, null, null, null, null),
                    PageRequest.of(0, 1)).getTotalElements();
            ajouterSiNonVide(actions, "Lignes à commander", "Demandes validées sans bon de commande",
                    "fa-shopping-cart", lignes, null, false, "/bon-commande/lignes-a-acheter");

            Object[] r = premiere(bonCommandeMereRepo.compterParStatutAvecRejets(
                    BonCommandeMere.StatutBonCommande.BROUILLON));
            long brouillons = nombre(r[0]);
            long rejetes = nombre(r[1]);
            ajouterSiNonVide(actions, "Bons de commande en brouillon",
                    rejetes > 0 ? "Dont " + rejetes + " rejeté(s) à corriger" : "À compléter puis soumettre",
                    "fa-file-alt", brouillons, jours(r[2], maintenant), rejetes > 0, "/bon-commande/list?statut=BROUILLON");
        }

        // ── Moyens Généraux : réception des bons de commande ──
        // (pas de compteur de bons de sortie en brouillon : un bon est créé et confirmé
        // dans une seule transaction, un brouillon n'est qu'un reste de création interrompue)
        if (admin || mg) {
            Object[] r = premiere(bonCommandeMereRepo.compterAReceptionner(
                    BonCommandeMere.StatutBonCommande.VALIDE, BonCommandeService.RECEPTIONS_OUVERTES, maintenant));
            long retard = nombre(r[1]);
            ajouterSiNonVide(actions, "Bons de commande à réceptionner",
                    retard > 0 ? "Dont " + retard + " en retard de livraison" : "Livraison attendue",
                    "fa-truck-loading", nombre(r[0]), null, retard > 0, "/bon-commande/list?aRecevoir=true");
        }

        // ── Bons de sortie à faire (Moyens Généraux ; IT pour le matériel informatique) ──
        // Demandes de matériel validées dont des articles à sortir sont de nouveau en stock
        // (après réception des achats, par exemple)
        // L'audit consulte les sorties de stock, mais n'a rien à y faire
        Set<DomaineSortie> domainesSortie = afg.achat.afgApprovAchat.service.securite.Habilitations.estAudit(auth)
                ? Set.of() : DomaineSortie.visibles(auth);
        if (!domainesSortie.isEmpty()) {
            ajouterSiNonVide(actions, "Bons de sortie à faire",
                    domainesSortie.equals(Set.of(DomaineSortie.IT))
                            ? "Matériel informatique de demandes validées, disponible en stock"
                            : "Demandes de matériel validées avec du stock disponible", "fa-dolly",
                    sortieAFaireService.nombrePretes(domainesSortie), null, false, "/bon-sortie/a-faire");
        }

        // ── Validateur M.G. : paiements directs à transmettre à la finance ──
        if (WorkflowService.peutTransmettreFinance(auth)) {
            Object[] r = premiere(demandeMereRepo.compterPaiementsDirects(StatutDemande.VALIDE,
                    DemandeMere.StatutTransmissionFinance.A_TRANSMETTRE));
            ajouterSiNonVide(actions, "Paiements directs à transmettre", "À envoyer à la Finance",
                    "fa-paper-plane", nombre(r[0]), jours(r[1], maintenant),
                    "/demande/paiements-directs?statutTransmission=A_TRANSMETTRE");
        }

        // ── Finance : paiements à effectuer ──
        if (WorkflowService.hasFinanceAccess(auth)) {
            Object[] r = premiere(demandeMereRepo.compterPaiementsDirects(StatutDemande.VALIDE,
                    DemandeMere.StatutTransmissionFinance.TRANSMISE_FINANCE));
            ajouterSiNonVide(actions, "Paiements directs à payer", "Transmis par les Moyens Généraux",
                    "fa-money-check-alt", nombre(r[0]), jours(r[1], maintenant),
                    "/demande/paiements-directs?statutTransmission=TRANSMISE_FINANCE");
        }

        // ── Finance : annulations demandées par les M.G. après transmission ──
        if (WorkflowService.hasFinanceAccess(auth)) {
            Object[] r = premiere(demandeMereRepo.compterAnnulationsAConfirmer());
            ajouterSiNonVide(actions, "Annulations de paiements à confirmer", "Demandées par les Moyens Généraux, paiement bloqué",
                    "fa-ban", nombre(r[0]), jours(r[1], maintenant),
                    "/demande/paiements-directs?statutTransmission=TRANSMISE_FINANCE");
        }

        // ── Missions (per diem) : une carte par étape où l'utilisateur a la main ──
        ajouterMissions(actions, current, auth, maintenant);

        // ── Stock (même périmètre que l'état de stock) ──
        if (admin || mg || role(auth, "IT")) {
            long alertes = (admin || mg)
                    ? stockAlerteService.countAlertes()
                    : stockAlerteService.getAlertesCountMaterielInformatique();
            ajouterSiNonVide(actions, "Articles en alerte de stock", "En rupture ou sous le seuil minimum",
                    "fa-exclamation-triangle", alertes, null, true, "/stock/etat-stock?etat=ALERTE");
        }

        return actions;
    }

    // ════════════════════════════════════════════════════════════════════════
    // 2. Mes demandes
    // ════════════════════════════════════════════════════════════════════════

    /** Une demande de l'utilisateur connecté, avec son étape actuelle. */
    public record MaDemande(String id, LocalDateTime date, String motif, String etape, String badge) {
    }

    /** Un refus reçu récemment : à quelle étape, par qui et pourquoi. */
    public record Refus(String demandeId, String motif, LocalDateTime date, String etape,
                        String par, String commentaire) {
    }

    public List<MaDemande> mesDernieresDemandes(Utilisateur current) {
        return demandeMereRepo.findTop5ByDemandeurIdOrderByDateDemandeDesc(current.getId()).stream()
                .map(d -> {
                    EtapeWorkflow e = EtapeWorkflow.fromStatut(d.getStatut());
                    String badge = e == EtapeWorkflow.VALIDE ? "bg-success"
                            : e == EtapeWorkflow.REFUSE ? "bg-danger"
                            : e == EtapeWorkflow.BROUILLON || e == EtapeWorkflow.ANNULEE ? "bg-secondary" : "bg-warning text-dark";
                    String libelle = e == null ? "—"
                            : e == EtapeWorkflow.VALIDE ? "Validée"
                            : e == EtapeWorkflow.REFUSE ? "Refusée"
                            : e == EtapeWorkflow.ANNULEE ? "Annulée" : e.getLibelleAttente();
                    return new MaDemande(d.getId(), d.getDateDemande(), d.getMotifEvoque(), libelle, badge);
                })
                .toList();
    }

    /** Refus des 30 derniers jours, un par demande (le plus récent). */
    public List<Refus> mesRefusRecents(Utilisateur current) {
        Map<String, Refus> parDemande = new LinkedHashMap<>();
        for (ValidationDemande v : validationDemandeRepo.refusRecus(current.getId(),
                LocalDateTime.now().minusDays(30), ValidationDemande.DecisionValidation.REFUSE)) {
            DemandeMere d = v.getDemandeMere();
            EtapeWorkflow e = v.getEtape() == null ? null : EtapeWorkflow.fromStatut(v.getEtape());
            parDemande.putIfAbsent(d.getId(), new Refus(
                    d.getId(), d.getMotifEvoque(), v.getDateAction(),
                    e == null || e.getLibelleValidateur() == null ? "—" : e.getLibelleValidateur(),
                    v.getValidateur() == null ? "—" : v.getValidateur().getPrenom() + " " + v.getValidateur().getNom(),
                    v.getCommentaire()));
        }
        return parDemande.values().stream().limit(5).toList();
    }

    // ════════════════════════════════════════════════════════════════════════
    // 3. Indicateurs d'achats et de délais (encadrement)
    // ════════════════════════════════════════════════════════════════════════

    public record Fournisseur(String nom, String devise, long nombreBons, double montant) {
    }

    /** Achats engagés dans une devise : jamais additionnés avec ceux d'une autre devise. */
    public record MontantDevise(String devise, long nombreBc, double montantTtc) {
        public double montantMoyen() { return nombreBc == 0 ? 0 : montantTtc / nombreBc; }
    }

    /** Durée moyenne passée à une étape de validation, sur les demandes qui l'ont franchie. */
    /** @param largeur part du délai le plus long (100 = étape la plus lente), pour la barre affichée */
    public record DelaiEtape(String etape, double joursMoyens, long nombre, int largeur) {
        public boolean plusLente() { return largeur == 100; }
    }

    /**
     * @param montants     achats engagés par devise, l'ariary en premier
     * @param totalAriary  contre-valeur en ariary de tous les achats engagés, toutes devises confondues
     */
    public record Indicateurs(long nombreBc, List<MontantDevise> montants, double totalAriary,
                              List<Fournisseur> topFournisseurs,
                              long bcValides, long bcRecus, Double tauxReception,
                              long bcEnRetard, long alertesStock,
                              List<DelaiEtape> delais,
                              DelaiLivraison delaiLivraison, IndicateursStock stock) {
    }

    /**
     * Délai de bout en bout (création de la demande → dernière sortie de stock confirmée) des
     * demandes entièrement livrées sur la période.
     *
     * @param tauxATemps part livrée au plus tard à la date souhaitée, en % ({@code null} sans date souhaitée)
     */
    public record DelaiLivraison(long nombre, Double joursMoyens, Double joursMedian, Double tauxATemps) {
    }

    /**
     * @param valeur           valeur du stock disponible (coût des lots FIFO), en ariary
     * @param dormants         articles en stock sans sortie depuis {@link #JOURS_DORMANT} jours
     * @param valeurDormante   valeur immobilisée dans ces articles
     * @param tauxServiceStock part des lignes de demande de la période servies depuis le stock, en %
     */
    public record IndicateursStock(double valeur, long articles, long dormants, double valeurDormante,
                                   Double tauxServiceStock, long lignesTypees) {
        public int getJoursDormant() { return JOURS_DORMANT; }
    }

    /** Ordre d'affichage des étapes (ordre du circuit). */
    private static final List<EtapeWorkflow> CIRCUIT = List.of(
            EtapeWorkflow.CREE, EtapeWorkflow.VALIDATION_N1, EtapeWorkflow.DECISION_CODEP,
            EtapeWorkflow.VALIDATION_N2, EtapeWorkflow.VALIDATION_N3, EtapeWorkflow.VALIDATION_N4);

    public Indicateurs indicateurs(LocalDate du, LocalDate au) {
        LocalDateTime debut = du.atStartOfDay();
        LocalDateTime fin = au.atTime(LocalTime.MAX);
        BonCommandeMere.StatutBonCommande valide = BonCommandeMere.StatutBonCommande.VALIDE;

        // Par devise ; les bons antérieurs (sans devise) sont en ariary
        Map<String, double[]> parDevise = new java.util.TreeMap<>();
        double totalAriary = 0;
        for (Object[] r : bonCommandeMereRepo.totauxValides(valide, debut, fin)) {
            double[] cumul = parDevise.computeIfAbsent(codeDevise(r[0]), k -> new double[2]);
            cumul[0] += nombre(r[1]);
            cumul[1] += r[2] == null ? 0 : ((Number) r[2]).doubleValue();
            totalAriary += r[3] == null ? 0 : ((Number) r[3]).doubleValue();
        }
        List<MontantDevise> montants = parDevise.entrySet().stream()
                .map(e -> new MontantDevise(e.getKey(), (long) e.getValue()[0], e.getValue()[1]))
                .sorted(java.util.Comparator.comparing((MontantDevise m) -> !Devise.CODE_REFERENCE.equals(m.devise()))
                        .thenComparing(MontantDevise::devise))
                .toList();
        long nombreBc = montants.stream().mapToLong(MontantDevise::nombreBc).sum();

        List<Fournisseur> top = bonCommandeMereRepo.topFournisseurs(valide, debut, fin, PageRequest.of(0, 5)).stream()
                .map(r -> new Fournisseur((String) r[0], codeDevise(r[1]), nombre(r[2]),
                        r[3] == null ? 0 : ((Number) r[3]).doubleValue()))
                .toList();

        long recus = 0;
        long total = 0;
        for (Object[] r : bonCommandeMereRepo.receptionsParStatut(valide, debut, fin)) {
            long n = nombre(r[1]);
            total += n;
            if (r[0] == BonCommandeMere.StatutReception.RECU || r[0] == BonCommandeMere.StatutReception.SOLDE) {
                recus += n;
            }
        }

        Object[] aRecevoir = premiere(bonCommandeMereRepo.compterAReceptionner(
                valide, BonCommandeService.RECEPTIONS_OUVERTES, LocalDateTime.now()));

        return new Indicateurs(
                nombreBc, montants, totalAriary,
                top,
                total, recus, total == 0 ? null : Math.round(recus * 1000.0 / total) / 10.0,
                nombre(aRecevoir[1]),
                stockAlerteService.countAlertes(),
                delaisParEtape(debut, fin),
                delaiLivraison(debut, fin),
                indicateursStock(debut, fin));
    }

    DelaiLivraison delaiLivraison(LocalDateTime debut, LocalDateTime fin) {
        Object[] r = premiere(demandeMereRepo.delaiLivraison(debut, fin));
        long n = nombre(r[0]);
        if (n == 0) return new DelaiLivraison(0, null, null, null);
        long avecDate = nombre(r[4]);
        return new DelaiLivraison(n, arrondi1(r[1]), arrondi1(r[2]),
                avecDate == 0 ? null : Math.round(nombre(r[3]) * 1000.0 / avecDate) / 10.0);
    }

    IndicateursStock indicateursStock(LocalDateTime debut, LocalDateTime fin) {
        Object[] valeur = premiere(lotStockRepo.valeurStock());
        Object[] dormants = premiere(lotStockRepo.articlesDormants(LocalDateTime.now().minusDays(JOURS_DORMANT)));
        long stock = 0, total = 0;
        for (Object[] r : demandeFilleRepo.lignesParTypeApprovisionnement(debut, fin)) {
            long n = nombre(r[1]);
            total += n;
            if (r[0] != null && "STOCK".equals(r[0].toString())) stock += n;
        }
        return new IndicateursStock(decimal(valeur[0]), nombre(valeur[1]),
                nombre(dormants[0]), decimal(dormants[1]),
                total == 0 ? null : Math.round(stock * 1000.0 / total) / 10.0, total);
    }

    private static Double arrondi1(Object o) {
        return o == null ? null : Math.round(((Number) o).doubleValue() * 10.0) / 10.0;
    }

    private static double decimal(Object o) {
        return o == null ? 0 : ((Number) o).doubleValue();
    }

    /**
     * Pour chaque demande émise sur la période, le temps passé à une étape va de son entrée
     * (dernière action de l'étape précédente, ou date de la demande) à sa sortie (dernière
     * action enregistrée à cette étape). L'étape où la demande se trouve encore est ignorée.
     */
    List<DelaiEtape> delaisParEtape(LocalDateTime debut, LocalDateTime fin) {
        Set<Integer> etapesSuivies = new HashSet<>();
        CIRCUIT.forEach(e -> etapesSuivies.add(e.getStatut()));

        // id demande -> [date de demande, statut actuel] et ses (étape, sortie)
        Map<String, Object[]> demandes = new HashMap<>();
        Map<String, List<Object[]>> sorties = new HashMap<>();
        for (Object[] r : validationDemandeRepo.dernieresActionsParEtape(debut, fin)) {
            String id = (String) r[0];
            int etape = ((Number) r[3]).intValue();
            if (!etapesSuivies.contains(etape) || r[4] == null) continue;
            demandes.putIfAbsent(id, new Object[]{r[1], r[2]});
            sorties.computeIfAbsent(id, k -> new ArrayList<>()).add(new Object[]{etape, r[4]});
        }

        Map<Integer, double[]> cumul = new HashMap<>(); // étape -> [somme des heures, nombre]
        sorties.forEach((id, liste) -> {
            liste.sort(Comparator.comparing(o -> (LocalDateTime) o[1]));
            LocalDateTime entree = (LocalDateTime) demandes.get(id)[0];
            int statutActuel = ((Number) demandes.get(id)[1]).intValue();
            for (Object[] s : liste) {
                int etape = (int) s[0];
                LocalDateTime sortie = (LocalDateTime) s[1];
                if (etape != statutActuel && entree != null) {
                    double heures = Math.max(0, Duration.between(entree, sortie).toMinutes() / 60.0);
                    double[] c = cumul.computeIfAbsent(etape, k -> new double[2]);
                    c[0] += heures;
                    c[1]++;
                }
                entree = sortie;
            }
        });

        double max = cumul.values().stream().filter(c -> c[1] > 0)
                .mapToDouble(c -> c[0] / c[1]).max().orElse(0);
        List<DelaiEtape> delais = new ArrayList<>();
        for (EtapeWorkflow e : CIRCUIT) {
            double[] c = cumul.get(e.getStatut());
            if (c == null || c[1] == 0) continue;
            double moyenneHeures = c[0] / c[1];
            int largeur = max <= 0 ? 0 : (int) Math.round(moyenneHeures * 100 / max);
            delais.add(new DelaiEtape(e.getLibelleValidateur(),
                    Math.round(moyenneHeures / 24 * 10) / 10.0, (long) c[1], largeur));
        }
        return delais;
    }

    /**
     * Missions qui attendent l'utilisateur, regroupées par étape (DRH, contrôle de gestion, S.G.,
     * Finance, RH MAKER). Même liste que la vue « À traiter » des missions
     * ({@link MissionWorkflowService#aTraiter}) : mêmes droits, quatre yeux compris. Les missions
     * sont peu nombreuses, d'où une liste plutôt qu'une requête d'agrégat.
     */
    private void ajouterMissions(List<Action> actions, Utilisateur current, Authentication auth,
                                 LocalDateTime maintenant) {
        Map<EtapeMission, List<Mission>> parEtape = new EnumMap<>(EtapeMission.class);
        for (Mission m : missionWorkflowService.aTraiter(current, auth)) {
            parEtape.computeIfAbsent(m.getStatut(), e -> new ArrayList<>()).add(m);
        }
        parEtape.forEach((etape, missions) -> {
            // Ancienneté : depuis la soumission, pour les seules étapes de validation
            LocalDateTime plusAncienne = null;
            if (etape.estUneValidation()) {
                for (Mission m : missions) plusAncienne = min(plusAncienne, m.getDateSoumission());
            }
            ajouterSiNonVide(actions, titreMission(etape), detailMission(etape), iconeMission(etape),
                    missions.size(), jours(plusAncienne, maintenant), "/mission?vue=a_traiter");
        });
    }

    private static String titreMission(EtapeMission etape) {
        return switch (etape) {
            case VALIDATION_DRH, VALIDATION_CG, VALIDATION_SG -> "Missions à valider";
            case EMISE -> "Avances de per diem à payer";
            case PAYEE -> "Décomptes de retour à saisir";
            case REGULARISATION_DRH -> "Décomptes de retour à valider";
            case SOLDE_A_REGLER -> "Soldes de per diem à régler";
            case ANNULEE -> "Reversements de per diem";
            default -> "Missions à traiter";
        };
    }

    private static String detailMission(EtapeMission etape) {
        return switch (etape) {
            case VALIDATION_DRH -> "Ordres de mission en attente du DRH";
            case VALIDATION_CG -> "Ordres de mission en attente du contrôle de gestion";
            case VALIDATION_SG -> "Ordres de mission en attente du S.G. (du D.G. pour les missions du S.G.)";
            case ANNULEE -> "Missions annulées après paiement de l'avance";
            default -> etape.getLibelle();
        };
    }

    private static String iconeMission(EtapeMission etape) {
        return switch (etape) {
            case VALIDATION_DRH, VALIDATION_CG, VALIDATION_SG -> "fa-plane-departure";
            case PAYEE, REGULARISATION_DRH -> "fa-file-invoice";
            default -> "fa-money-bill-wave";
        };
    }

    // ════════════════════════════════════════════════════════════════════════
    // Utilitaires
    // ════════════════════════════════════════════════════════════════════════

    private static boolean role(Authentication auth, String role) {
        return afg.achat.afgApprovAchat.service.securite.Habilitations.aRole(auth, role);
    }

    private static void ajouterSiNonVide(List<Action> actions, String titre, String detail, String icone,
                                         long nombre, Long jours, String url) {
        ajouterSiNonVide(actions, titre, detail, icone, nombre, jours,
                jours != null && jours > JOURS_AVANT_RETARD, url);
    }

    private static void ajouterSiNonVide(List<Action> actions, String titre, String detail, String icone,
                                         long nombre, Long jours, boolean urgent, String url) {
        if (nombre > 0) actions.add(new Action(titre, detail, icone, nombre, jours, urgent, url));
    }

    /** Première ligne d'un agrégat sans GROUP BY (toujours une ligne). */
    private static Object[] premiere(List<Object[]> lignes) {
        return lignes.isEmpty() ? new Object[]{0L, null, null} : lignes.get(0);
    }

    private static long nombre(Object valeur) {
        return valeur == null ? 0 : ((Number) valeur).longValue();
    }

    /** Code de devise d'un agrégat ; un bon sans devise (antérieur) est en ariary. */
    private static String codeDevise(Object valeur) {
        return valeur == null ? Devise.CODE_REFERENCE : valeur.toString().toUpperCase();
    }

    private static Long jours(Object date, LocalDateTime maintenant) {
        return date instanceof LocalDateTime d ? Math.max(0, ChronoUnit.DAYS.between(d, maintenant)) : null;
    }

    private static LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) ? a : b;
    }
}
