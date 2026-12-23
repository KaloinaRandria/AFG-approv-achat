package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.Article;
import afg.achat.afgApprovAchat.model.Famille;
import afg.achat.afgApprovAchat.model.VEtatStock;
import afg.achat.afgApprovAchat.model.audit.DomaineAudit;
import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.model.audit.JournalConnexion;
import afg.achat.afgApprovAchat.model.audit.PisteAudit;
import afg.achat.afgApprovAchat.model.audit.TypeExtraction;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonLivraison.BonLivraisonMere;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.fournisseur.Fournisseur;
import afg.achat.afgApprovAchat.model.paiement.PaiementDirect;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.stock.inventaire.Inventaire;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Role;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonCommande.BonCommandeFilleRepo;
import afg.achat.afgApprovAchat.repository.bonLivraison.BonLivraisonFilleRepo;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieFilleRepo;
import afg.achat.afgApprovAchat.repository.demande.DemandeFilleRepo;
import afg.achat.afgApprovAchat.repository.demande.DemandeMereSpec;
import afg.achat.afgApprovAchat.repository.paiement.PaiementDirectRepo;
import afg.achat.afgApprovAchat.repository.utilisateur.UtilisateurRepo;
import afg.achat.afgApprovAchat.repository.utilisateur.UtilisateurSpecification;
import afg.achat.afgApprovAchat.service.ArticleService;
import afg.achat.afgApprovAchat.service.BonSortieService;
import afg.achat.afgApprovAchat.service.VEtatStockService;
import afg.achat.afgApprovAchat.service.audit.Constat;
import afg.achat.afgApprovAchat.service.audit.ControleAudit;
import afg.achat.afgApprovAchat.service.audit.ControleAuditService;
import afg.achat.afgApprovAchat.service.audit.JournalConnexionService;
import afg.achat.afgApprovAchat.service.audit.Periode;
import afg.achat.afgApprovAchat.service.audit.PisteAuditService;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeService;
import afg.achat.afgApprovAchat.service.bonlivraison.BonLivraisonMereService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.fournisseur.FournisseurService;
import afg.achat.afgApprovAchat.service.perdiem.MissionService;
import afg.achat.afgApprovAchat.service.securite.DomaineSortie;
import afg.achat.afgApprovAchat.service.stock.InventaireService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static afg.achat.afgApprovAchat.service.extraction.Libelles.*;

/**
 * Listes extraites en Excel par l'audit. Chaque extraction passe par la recherche de la page
 * correspondante : le fichier contient ce que la liste affiche, toutes pages confondues.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ExtractionListeService {

    /** Au-delà, l'extraction est refusée plutôt que tronquée. */
    static final int LIGNES_MAX = 10_000;

    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final DemandeMereService demandeMereService;
    private final DemandeFilleRepo demandeFilleRepo;
    private final PaiementDirectRepo paiementDirectRepo;
    private final BonCommandeService bonCommandeService;
    private final BonCommandeFilleRepo bonCommandeFilleRepo;
    private final BonLivraisonMereService bonLivraisonMereService;
    private final BonLivraisonFilleRepo bonLivraisonFilleRepo;
    private final BonSortieService bonSortieService;
    private final BonSortieFilleRepo bonSortieFilleRepo;
    private final InventaireService inventaireService;
    private final VEtatStockService vEtatStockService;
    private final ArticleService articleService;
    private final FournisseurService fournisseurService;
    private final MissionService missionService;
    private final UtilisateurRepo utilisateurRepo;
    private final PisteAuditService pisteAuditService;
    private final JournalConnexionService journalConnexionService;
    private final ControleAuditService controleAuditService;
    private final EntityManager entityManager;

    // ── Demandes ─────────────────────────────────────────────────────────────

    /** Filtres communs à la liste des demandes et à celle des paiements directs. */
    public record RechercheDemande(String num, String demandeur, String type, String typeDemande, String priorite,
                                   String motif, LocalDate du, LocalDate au, String sort, String dir) {

        DemandeMereSpec.SearchCriteria.Builder criteres() {
            return DemandeMereSpec.SearchCriteria.builder()
                    .num(num).demandeur(demandeur).type(type).typeDemande(typeDemande).priorite(priorite).motif(motif)
                    .dateFrom(DemandeMereService.toFrom(du)).dateTo(DemandeMereService.toTo(au));
        }

        Filtres filtres() {
            return new Filtres().avec("N° demande", num).avec("Demandeur", demandeur).avec("Nature", type)
                    .avec("Type", typeDemande).avec("Priorité", priorite).avec("Motif", motif)
                    .avec("Du", date(du)).avec("Au", date(au));
        }
    }

    /** Toutes les demandes, refusées et annulées comprises ; parmi les brouillons, ceux de l'auditeur seulement. */
    public Extraction demandes(RechercheDemande r, Integer statut, Utilisateur auditeur) {
        Integer filtre = statut == null || statut == 0 ? null : statut;
        List<DemandeMere> demandes = tout(TypeExtraction.DEMANDES, demandeMereService.search(
                r.criteres().statut(filtre).masquerRefusees(false).brouillonsDe(auditeur.getId()).build(),
                0, LIGNES_MAX, r.sort(), r.dir()));
        return fichier(TypeExtraction.DEMANDES, auditeur,
                r.filtres().avec("Statut", filtre == null ? null : StatutDemande.getLibelle(filtre)), demandes.size(),
                x -> x.feuille("Demandes", Colonnes.DEMANDES, demandes)
                        .feuille("Lignes", Colonnes.LIGNES_DEMANDE, lignes(demandes, demandeFilleRepo::lignesDesDemandes)));
    }

    public Extraction paiementsDirects(RechercheDemande r, DemandeMere.StatutTransmissionFinance statut, Utilisateur auditeur) {
        List<DemandeMere.StatutTransmissionFinance> visibles = List.of(DemandeMere.StatutTransmissionFinance.A_TRANSMETTRE,
                DemandeMere.StatutTransmissionFinance.TRANSMISE_FINANCE, DemandeMere.StatutTransmissionFinance.PAYEE,
                DemandeMere.StatutTransmissionFinance.ANNULEE);
        DemandeMere.StatutTransmissionFinance filtre = statut != null && visibles.contains(statut) ? statut : null;
        List<DemandeMere> demandes = tout(TypeExtraction.PAIEMENTS_DIRECTS, demandeMereService.search(
                r.criteres().statut(filtre == DemandeMere.StatutTransmissionFinance.ANNULEE
                                ? StatutDemande.ANNULEE : StatutDemande.VALIDE).paiementDirectOnly(true)
                        .statutTransmissionFinance(filtre)
                        .statutsTransmissionFinance(filtre == null ? visibles : null).build(),
                0, LIGNES_MAX, r.sort(), r.dir()));
        Map<String, PaiementDirect> paiements = lignes(demandes.stream().map(DemandeMere::getId).toList(),
                paiementDirectRepo::findByDemandeIdIn).stream()
                .collect(Collectors.toMap(p -> p.getDemande().getId(), Function.identity(), (a, b) -> a));
        Function<DemandeMere, PaiementDirect> p = d -> paiements.get(d.getId());

        List<Colonne<DemandeMere>> colonnes = List.of(
                new Colonne<>("N° demande", DemandeMere::getId),
                new Colonne<>("Date", DemandeMere::getDateDemande),
                new Colonne<>("Demandeur", d -> nom(d.getDemandeur())),
                new Colonne<>("Motif", DemandeMere::getMotifEvoque),
                new Colonne<>("Statut", d -> transmission(d.getStatutTransmissionFinance())),
                new Colonne<>("Devise", DemandeMere::getCodeDevise),
                new Colonne<>("Total estimé", DemandeMere::getTotalEstime),
                new Colonne<>("Total estimé (Ar)", DemandeMere::getTotalEstimeAriary),
                new Colonne<>("Transmis par", d -> nom(d.getTransmisFinancePar())),
                new Colonne<>("Transmis le", DemandeMere::getDateTransmissionFinance),
                new Colonne<>("Payé par", d -> si(p.apply(d), x -> nom(x.getPayePar()))),
                new Colonne<>("Payé le", d -> si(p.apply(d), PaiementDirect::getDatePaiement)),
                new Colonne<>("Montant payé", d -> si(p.apply(d), PaiementDirect::getMontantPaye)),
                new Colonne<>("Devise payée", d -> si(p.apply(d), PaiementDirect::getCodeDevise)),
                new Colonne<>("Taux du paiement", d -> si(p.apply(d), PaiementDirect::getTauxChange)),
                new Colonne<>("Montant payé (Ar)", d -> si(p.apply(d), PaiementDirect::getMontantPayeAriary)),
                new Colonne<>("Commentaire du paiement", d -> si(p.apply(d), PaiementDirect::getCommentairePaiement)),
                new Colonne<>("Annulation demandée le", d -> si(p.apply(d), PaiementDirect::getDateAnnulationDemandee)),
                new Colonne<>("Annulé par", d -> nom(d.getAnnulePar())),
                new Colonne<>("Annulé le", DemandeMere::getDateAnnulation),
                new Colonne<>("Motif de l'annulation", DemandeMere::getMotifAnnulation));
        return fichier(TypeExtraction.PAIEMENTS_DIRECTS, auditeur, r.filtres().avec("Statut", transmission(filtre)),
                demandes.size(), x -> x.feuille("Paiements directs", colonnes, demandes));
    }

    // ── Commandes, livraisons, sorties ───────────────────────────────────────

    public Extraction bonsCommande(BonCommandeService.Recherche r, Utilisateur auditeur) {
        List<BonCommandeMere> bons = tout(TypeExtraction.BONS_COMMANDE, bonCommandeService.rechercher(r, page()));
        return fichier(TypeExtraction.BONS_COMMANDE, auditeur,
                new Filtres().avec("N° bon", r.numero()).avec("Fournisseur", r.fournisseur()).avec("Objet", r.objet())
                        .avec("Demande", r.demande()).avec("Article", r.article()).avec("Statut", statut(r.statut()))
                        .avec("À réceptionner", r.aRecevoirSeulement() ? "oui" : null)
                        .avec("Du", date(r.du())).avec("Au", date(r.au())), bons.size(),
                x -> x.feuille("Bons de commande", Colonnes.BONS_COMMANDE, bons)
                        .feuille("Lignes", Colonnes.LIGNES_COMMANDE, lignes(bons, bonCommandeFilleRepo::lignesDesBons)));
    }

    public Extraction bonsLivraison(BonLivraisonMereService.Recherche r, Utilisateur auditeur) {
        List<BonLivraisonMere> bons = tout(TypeExtraction.BONS_LIVRAISON, bonLivraisonMereService.rechercher(r, page()));
        return fichier(TypeExtraction.BONS_LIVRAISON, auditeur,
                new Filtres().avec("N° bon", r.numero()).avec("Fournisseur", r.fournisseur())
                        .avec("Bon de commande", r.bonCommande()).avec("Article", r.article())
                        .avec("Devise", cherche(Devise.class, r.deviseId(), Devise::getAcronyme)).avec("Origine", r.origine())
                        .avec("Du", date(r.du())).avec("Au", date(r.au())), bons.size(),
                x -> x.feuille("Bons de livraison", Colonnes.BONS_LIVRAISON, bons)
                        .feuille("Lignes", Colonnes.LIGNES_LIVRAISON, lignes(bons, bonLivraisonFilleRepo::lignesDesBons)));
    }

    public Extraction bonsSortie(BonSortieMere.StatutBonSortie statut, LocalDate du, LocalDate au, String numero,
                                 String demandeur, String article, Utilisateur auditeur) {
        // Même règle que la liste : un statut qu'elle ne propose pas est ignoré
        BonSortieMere.StatutBonSortie filtre = statut != null && BonSortieService.STATUTS_LISTE.contains(statut) ? statut : null;
        List<BonSortieMere> bons = tout(TypeExtraction.BONS_SORTIE, bonSortieService.rechercher(
                filtre, du, au, numero, demandeur, article, DomaineSortie.TOUS, page()));
        return fichier(TypeExtraction.BONS_SORTIE, auditeur,
                new Filtres().avec("N° bon / demande", numero).avec("Demandeur", demandeur).avec("Article", article)
                        .avec("Statut", statut(filtre)).avec("Du", date(du)).avec("Au", date(au)), bons.size(),
                x -> x.feuille("Bons de sortie", Colonnes.BONS_SORTIE, bons)
                        .feuille("Lignes", Colonnes.LIGNES_SORTIE, lignes(bons, bonSortieFilleRepo::lignesDesBons)));
    }

    // ── Stock ────────────────────────────────────────────────────────────────

    /** @param famille {@code 0} : inventaires complets ; {@code null} : tous */
    public Extraction inventaires(Inventaire.Statut statut, Integer famille, LocalDate du, LocalDate au,
                                  String reference, Utilisateur auditeur) {
        List<Inventaire> inventaires = tout(TypeExtraction.INVENTAIRES,
                inventaireService.rechercher(statut, famille, du, au, reference, page()));
        Map<Integer, InventaireService.Synthese> syntheses =
                inventaireService.syntheses(inventaires.stream().map(Inventaire::getId).toList());
        Function<Inventaire, InventaireService.Synthese> s =
                i -> syntheses.getOrDefault(i.getId(), InventaireService.Synthese.VIDE);
        List<Colonne<Inventaire>> colonnes = List.of(
                new Colonne<>("Référence", Inventaire::getReference),
                new Colonne<>("Périmètre", Inventaire::getLibellePerimetre),
                new Colonne<>("Statut", i -> si(i.getStatut(), Inventaire.Statut::getLibelle)),
                new Colonne<>("Ouvert le", Inventaire::getDateOuverture),
                new Colonne<>("Ouvert par", i -> nom(i.getCreePar())),
                new Colonne<>("Soumis le", Inventaire::getDateSoumission),
                new Colonne<>("Soumis par", i -> nom(i.getSoumisPar())),
                new Colonne<>("Clôturé le", Inventaire::getDateCloture),
                new Colonne<>("Validé par", i -> nom(i.getValidePar())),
                new Colonne<>("Par intérim de", i -> nom(i.getValidePour())),
                new Colonne<>("Articles", i -> s.apply(i).lignes()),
                new Colonne<>("Articles comptés", i -> s.apply(i).comptees()),
                new Colonne<>("Écarts", i -> s.apply(i).ecarts()),
                new Colonne<>("Valeur des écarts + (Ar)", i -> s.apply(i).valeurPlus()),
                new Colonne<>("Valeur des écarts − (Ar)", i -> s.apply(i).valeurMoins()),
                new Colonne<>("Motif du rejet", Inventaire::getMotifRejet),
                new Colonne<>("Commentaire", Inventaire::getCommentaire));
        String perimetre = famille == null ? null : famille == 0 ? "inventaire complet"
                : cherche(Famille.class, famille, Famille::getDescription);
        return fichier(TypeExtraction.INVENTAIRES, auditeur,
                new Filtres().avec("Référence", reference).avec("Famille", perimetre)
                        .avec("Statut", si(statut, Inventaire.Statut::getLibelle)).avec("Du", date(du)).avec("Au", date(au)),
                inventaires.size(), x -> x.feuille("Inventaires", colonnes, inventaires));
    }

    public Extraction etatStock(String code, String designation, String udm, String etat, Integer famille, Utilisateur auditeur) {
        List<VEtatStock> stock = tout(TypeExtraction.ETAT_STOCK,
                vEtatStockService.searchEtatStockMulti(code, designation, udm, etat, famille, false, page()));
        List<Colonne<VEtatStock>> colonnes = List.of(
                new Colonne<>("Code article", VEtatStock::getCodeArticle),
                new Colonne<>("Désignation", VEtatStock::getDesignation),
                new Colonne<>("Unité", VEtatStock::getUdm),
                new Colonne<>("Seuil minimum", v -> nombre(v.getSeuilMin())),
                new Colonne<>("Total entré", v -> nombre(v.getTotalEntree())),
                new Colonne<>("Total sorti", v -> nombre(v.getTotalSortie())),
                new Colonne<>("Stock disponible", v -> nombre(v.getStockDisponible())));
        return fichier(TypeExtraction.ETAT_STOCK, auditeur,
                new Filtres().avec("Code", code).avec("Désignation", designation).avec("Unité", udm).avec("État", etat)
                        .avec("Famille", cherche(Famille.class, famille, Famille::getDescription)),
                stock.size(), x -> x.feuille("État de stock", colonnes, stock));
    }

    public Extraction articles(String code, String designation, String famille, String udm, Utilisateur auditeur) {
        List<Article> articles = tout(TypeExtraction.ARTICLES,
                articleService.searchArticlesMulti(code, designation, famille, udm, page()));
        List<Colonne<Article>> colonnes = List.of(
                new Colonne<>("Code article", Article::getCodeArticle),
                new Colonne<>("Désignation", Article::getDesignation),
                new Colonne<>("Famille", a -> si(a.getFamille(), Famille::getDescription)),
                new Colonne<>("Unité", a -> si(a.getUdm(), u -> u.getDescription())),
                new Colonne<>("Seuil minimum", Article::getSeuilMin),
                new Colonne<>("Actif", Article::estActif));
        return fichier(TypeExtraction.ARTICLES, auditeur,
                new Filtres().avec("Code", code).avec("Désignation", designation).avec("Famille", famille).avec("Unité", udm),
                articles.size(), x -> x.feuille("Articles", colonnes, articles));
    }

    // ── Fournisseurs, missions, utilisateurs ─────────────────────────────────

    public Extraction fournisseurs(String nom, String mail, String contact, Utilisateur auditeur) {
        List<Fournisseur> fournisseurs = tout(TypeExtraction.FOURNISSEURS,
                fournisseurService.rechercher(nom, mail, contact, page()));
        List<Colonne<Fournisseur>> colonnes = List.of(
                new Colonne<>("Identifiant", Fournisseur::getId),
                new Colonne<>("Nom", Fournisseur::getNom),
                new Colonne<>("Acronyme", Fournisseur::getAcronyme),
                new Colonne<>("E-mail", Fournisseur::getMail),
                new Colonne<>("Contact", Fournisseur::getContact),
                new Colonne<>("Adresse", Fournisseur::getAdressePhysique),
                new Colonne<>("Description", Fournisseur::getDescription));
        return fichier(TypeExtraction.FOURNISSEURS, auditeur,
                new Filtres().avec("Nom", nom).avec("E-mail", mail).avec("Contact", contact),
                fournisseurs.size(), x -> x.feuille("Fournisseurs", colonnes, fournisseurs));
    }

    public Extraction missions(EtapeMission statut, Authentication auth, Utilisateur auditeur) {
        List<Mission> missions = tout(TypeExtraction.MISSIONS, missionService.toutes(auth, auditeur, statut, page()));
        List<Colonne<Mission>> colonnes = List.of(
                new Colonne<>("N° mission", Mission::getId),
                new Colonne<>("N° ordre de mission", Mission::getNumeroOm),
                new Colonne<>("Missionnaire", m -> nom(m.getMissionnaire())),
                new Colonne<>("Fonction", Mission::getFonctionMissionnaire),
                new Colonne<>("Objet", Mission::getObjet),
                new Colonne<>("Départ de", Mission::getVilleDepart),
                new Colonne<>("Destination", Mission::getDestination),
                new Colonne<>("Zone", m -> si(m.getZone(), z -> z.getLibelle())),
                new Colonne<>("Départ", Mission::getDateDepartAller),
                new Colonne<>("Retour", Mission::getDateArriveeRetour),
                new Colonne<>("Transport", m -> si(m.getTransport(), t -> t.getType())),
                new Colonne<>("Ligne budgétaire", m -> centre(m.getCentreBudgetaire())),
                new Colonne<>("Statut", m -> si(m.getStatut(), EtapeMission::getLibelle)),
                new Colonne<>("Jours", Mission::getNbJours),
                new Colonne<>("Taux journalier", Mission::getTauxJournalier),
                new Colonne<>("Per diem", Mission::getMontantPerDiem),
                new Colonne<>("Devise", m -> si(m.getDevise(), Devise::getAcronyme)),
                new Colonne<>("Motif de l'ajustement", Mission::getMotifAjustement),
                new Colonne<>("Départ réel", Mission::getDateDepartReelle),
                new Colonne<>("Retour réel", Mission::getDateRetourReelle),
                new Colonne<>("Jours réels", Mission::getNbJoursReels),
                new Colonne<>("Per diem réel", Mission::getMontantReel),
                new Colonne<>("Saisie par", m -> nom(m.getSaisiPar())),
                new Colonne<>("Saisie le", Mission::getDateCreation),
                new Colonne<>("Annulée par", m -> nom(m.getAnnulePar())),
                new Colonne<>("Motif d'annulation", Mission::getMotifAnnulation));
        return fichier(TypeExtraction.MISSIONS, auditeur, new Filtres().avec("Statut", si(statut, EtapeMission::getLibelle)),
                missions.size(), x -> x.feuille("Missions", colonnes, missions));
    }

    /** Comptes et rôles. @param actif {@code null} : comptes actifs et inactifs */
    public Extraction utilisateurs(String recherche, Integer serviceId, Integer roleId, Boolean actif, Utilisateur auditeur) {
        List<Utilisateur> utilisateurs = tout(TypeExtraction.UTILISATEURS, utilisateurRepo.findAll(
                UtilisateurSpecification.rechercher(recherche, serviceId, roleId, actif),
                PageRequest.of(0, LIGNES_MAX, Sort.by("nom", "prenom", "id"))));
        List<Colonne<Utilisateur>> colonnes = List.of(
                new Colonne<>("Nom", Utilisateur::getNom),
                new Colonne<>("Prénom", Utilisateur::getPrenom),
                new Colonne<>("E-mail", Utilisateur::getMail),
                new Colonne<>("Poste", u -> si(u.getPoste(), p -> p.getPoste())),
                new Colonne<>("Direction", Libelles::direction),
                new Colonne<>("Supérieur", u -> nom(u.getSuperieurHierarchique())),
                new Colonne<>("Rôles", u -> u.getRoles().stream().map(Role::getRole).sorted().collect(Collectors.joining(", "))),
                new Colonne<>("Validateurs assignés", u -> u.getValidateurs().stream().map(Libelles::nom).sorted()
                        .collect(Collectors.joining(", "))),
                new Colonne<>("Actif", Utilisateur::isActif));
        return fichier(TypeExtraction.UTILISATEURS, auditeur,
                new Filtres().avec("Recherche", recherche)
                        .avec("Direction", cherche(afg.achat.afgApprovAchat.model.util.Service.class, serviceId, s -> s.getLibelle()))
                        .avec("Rôle", cherche(Role.class, roleId, Role::getRole))
                        .avec("Comptes", actif == null ? "actifs et inactifs" : actif ? "actifs" : "inactifs"),
                utilisateurs.size(), x -> x.feuille("Utilisateurs", colonnes, utilisateurs));
    }

    // ── Piste d'audit, connexions, contrôles ─────────────────────────────────

    public Extraction piste(DomaineAudit domaine, String auteur, String texte, Periode periode, Utilisateur auditeur) {
        List<PisteAudit> actions = tout(TypeExtraction.PISTE_AUDIT,
                pisteAuditService.rechercher(domaine, auteur, texte, periode, page()));
        List<Colonne<PisteAudit>> colonnes = List.of(
                new Colonne<>("Date", PisteAudit::getDate),
                new Colonne<>("Domaine", a -> a.getDomaine().getLibelle()),
                new Colonne<>("Référence", PisteAudit::getReference),
                new Colonne<>("Action", PisteAudit::getAction),
                new Colonne<>("Auteur", PisteAudit::getAuteur),
                new Colonne<>("Détail", PisteAudit::getDetail));
        return fichier(TypeExtraction.PISTE_AUDIT, auditeur,
                new Filtres().avec("Domaine", si(domaine, DomaineAudit::getLibelle)).avec("Auteur", auteur)
                        .avec("Recherche", texte).avec("Du", date(periode.du())).avec("Au", date(periode.au())),
                actions.size(), x -> x.feuille("Piste d'audit", colonnes, actions));
    }

    public Extraction connexions(EvenementConnexion evenement, String texte, Periode periode, Utilisateur auditeur) {
        List<JournalConnexion> lignes = tout(TypeExtraction.CONNEXIONS,
                journalConnexionService.rechercher(evenement, texte, periode, page()));
        List<Colonne<JournalConnexion>> colonnes = List.of(
                new Colonne<>("Date", JournalConnexion::getDate),
                new Colonne<>("Événement", c -> c.getEvenement().getLibelle()),
                new Colonne<>("Adresse saisie", JournalConnexion::getIdentifiant),
                new Colonne<>("Compte", c -> nom(c.getUtilisateur())),
                new Colonne<>("Motif de l'échec", JournalConnexion::getMotif),
                new Colonne<>("Adresse IP", JournalConnexion::getAdresseIp),
                new Colonne<>("Navigateur", JournalConnexion::getNavigateur));
        return fichier(TypeExtraction.CONNEXIONS, auditeur,
                new Filtres().avec("Événement", si(evenement, EvenementConnexion::getLibelle)).avec("Recherche", texte)
                        .avec("Du", date(periode.du())).avec("Au", date(periode.au())),
                lignes.size(), x -> x.feuille("Connexions", colonnes, lignes));
    }

    /** Constats d'un contrôle. */
    public Extraction controle(ControleAudit controle, Periode periode, Utilisateur auditeur) {
        if (controle == null) {
            throw new ExtractionImpossibleException(TypeExtraction.CONTROLES, "Choisissez un contrôle à extraire.");
        }
        List<Constat> constats = tout(TypeExtraction.CONTROLES, controleAuditService.rechercher(controle, periode, page()));
        List<Colonne<Constat>> colonnes = List.of(
                new Colonne<>("Date", Constat::date),
                new Colonne<>("Domaine", c -> c.domaine().getLibelle()),
                new Colonne<>("Référence", Constat::reference),
                new Colonne<>("Personne", Constat::personne),
                new Colonne<>("Constat", Constat::detail),
                new Colonne<>("Montant (Ar)", Constat::montant));
        Filtres filtres = new Filtres().avec("Contrôle", controle.getLibelle());
        if (controle.isPeriode()) filtres.avec("Du", date(periode.du())).avec("Au", date(periode.au()));
        return fichier(TypeExtraction.CONTROLES, auditeur, filtres, constats.size(),
                x -> x.feuille("Constats", colonnes, constats));
    }

    // ── Outils ───────────────────────────────────────────────────────────────

    private static Pageable page() {
        return PageRequest.of(0, LIGNES_MAX);
    }

    /** Contenu de la recherche ; refus au-delà de {@link #LIGNES_MAX} : un fichier tronqué tromperait l'auditeur. */
    static <T> List<T> tout(TypeExtraction type, Page<T> page) {
        if (page.getTotalElements() > LIGNES_MAX) {
            throw new ExtractionImpossibleException(type, "Extraction trop volumineuse : " + page.getTotalElements()
                    + " lignes, pour un maximum de " + LIGNES_MAX + ". Ajoutez un filtre (une période par exemple).");
        }
        return page.getContent();
    }

    private static <T, L> List<L> lignes(Collection<T> parents, Function<Collection<T>, List<L>> recherche) {
        return parents.isEmpty() ? List.of() : recherche.apply(parents);
    }

    private <T> String cherche(Class<T> type, Integer id, Function<T, String> libelle) {
        if (id == null) return null;
        T objet = entityManager.find(type, id);
        return objet == null ? "n° " + id : libelle.apply(objet);
    }

    private static String date(LocalDate d) {
        return d == null ? null : d.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    private static Extraction fichier(TypeExtraction type, Utilisateur auditeur, Filtres filtres, int nbLignes,
                                      java.util.function.Consumer<ClasseurExcel> feuilles) {
        LocalDateTime maintenant = LocalDateTime.now();
        ClasseurExcel classeur = new ClasseurExcel().fiche("Extraction",
                entete(type.getLibelle(), auditeur, maintenant, filtres.texte(), nbLignes));
        feuilles.accept(classeur);
        return new Extraction(type, null, filtres.texte(), nbLignes,
                "audit-" + type.getCode() + "-" + maintenant.format(HORODATAGE) + ".xlsx", classeur.octets());
    }

    /** Première feuille : ce qui a été extrait, par qui, quand et avec quels filtres. */
    private static Map<String, Object> entete(String donnees, Utilisateur auditeur, LocalDateTime date, String filtres, int nbLignes) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("Données", donnees);
        m.put("Extrait le", date);
        m.put("Extrait par", nom(auditeur));
        m.put("Filtres", filtres == null ? "Aucun (liste complète)" : filtres);
        m.put("Nombre de lignes", nbLignes);
        return m;
    }
}
