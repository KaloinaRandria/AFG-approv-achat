package afg.achat.afgApprovAchat.service.bonCommande;

import afg.achat.afgApprovAchat.model.Article;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeFille;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.EtapeValidation;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.StatutBonCommande;
import afg.achat.afgApprovAchat.model.fournisseur.Fournisseur;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonCommande.BonCommandeMereRepo;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.util.TypeDemande;
import afg.achat.afgApprovAchat.service.ArticleService;
import afg.achat.afgApprovAchat.service.demande.DemandeFilleService;
import afg.achat.afgApprovAchat.service.fournisseur.AdresseFournisseurService;
import afg.achat.afgApprovAchat.service.interim.DroitDecision;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.service.fournisseur.FournisseurService;
import afg.achat.afgApprovAchat.service.fournisseur.ResponsableFournisseurService;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.service.util.DeviseService;
import afg.achat.afgApprovAchat.service.util.IdGenerator;
import afg.achat.afgApprovAchat.service.workflow.WorkflowException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bon de commande créé manuellement (sans demande d'achat) et son circuit de validation.
 *
 * <p>Circuit : un créateur (Moyens Généraux) saisit le bon en brouillon et le soumet ;
 * les Moyens Généraux habilités CHECKER (MOYENS_GENERAUX + CHECKER) le valident, puis le S.G. (rôle SG) donne la
 * validation finale. Un rejet, à l'une ou l'autre étape, renvoie le bon en brouillon
 * avec son motif. L'administrateur peut agir à chaque étape. Une personne absente est remplacée par son
 * intérimaire ({@link #droits}), dont la décision est enregistrée avec le nom du titulaire.</p>
 *
 * <p>Chaque action fait tous ses contrôles avant la première écriture ; une
 * {@link WorkflowException} porte le message à afficher.</p>
 */
@Service
@RequiredArgsConstructor
public class BonCommandeManuelService {

    /** Écart toléré sur les quantités décimales. */
    private static final double TOLERANCE = 0.001;

    private final BonCommandeMereRepo bonCommandeMereRepo;
    private final FournisseurService fournisseurService;
    private final AdresseFournisseurService adresseFournisseurService;
    private final ResponsableFournisseurService responsableFournisseurService;
    private final ArticleService articleService;
    private final DemandeFilleService demandeFilleService;
    private final afg.achat.afgApprovAchat.service.demande.DemandeMereService demandeMereService;
    private final BesoinAchatService besoinAchatService;
    private final IdGenerator idGenerator;
    private final DeviseService deviseService;
    private final afg.achat.afgApprovAchat.service.util.CoursOfficielService coursOfficielService;
    private final InterimService interimService;

    // ── Droits ───────────────────────────────────────────────────────────────

    /** Créer un bon manuel : Moyens Généraux (avec ou sans MAKER) ou administrateur. */
    public static boolean peutCreer(Authentication auth) {
        return afg.achat.afgApprovAchat.service.securite.Habilitations.peutCreer(auth,
                afg.achat.afgApprovAchat.service.securite.Habilitations.MG, "MOYENS_GENERAUX");
    }

    /** Modifier avec le formulaire du bon manuel : un bon manuel encore en brouillon, par un créateur. */
    public static boolean peutModifier(BonCommandeMere bc, Authentication auth) {
        return bc.estManuel() && bc.getStatut() == StatutBonCommande.BROUILLON && peutCreer(auth);
    }

    /**
     * Soumettre à validation ou annuler un brouillon : bon manuel (créateur) ou bon issu
     * d'une demande (Moyens Généraux). Les deux suivent le même circuit de validation.
     */
    public static boolean peutSoumettre(BonCommandeMere bc, Authentication auth) {
        if (bc.getStatut() != StatutBonCommande.BROUILLON) return false;
        return bc.estManuel() ? peutCreer(auth) : BonCommandeDemandeService.peutGerer(auth);
    }

    /**
     * Valider ou rejeter en son nom : le bon attend une validation, l'utilisateur a le rôle de cette étape
     * et n'est ni le créateur ni celui qui a soumis le bon (quatre yeux, sauf administrateur).
     */
    public static boolean peutValider(BonCommandeMere bc, Utilisateur current, Authentication auth) {
        return aLeRoleDeLEtape(bc, auth) && respecteQuatreYeux(bc, current, auth);
    }

    private static boolean aLeRoleDeLEtape(BonCommandeMere bc, Authentication auth) {
        if (bc.getStatut() != StatutBonCommande.EN_ATTENTE_VALIDATION || bc.getEtapeValidation() == null) {
            return false;
        }
        return Habilitations.aRole(auth, bc.getEtapeValidation().getRole())
                || Habilitations.estAdmin(auth);
    }

    private static boolean respecteQuatreYeux(BonCommandeMere bc, Utilisateur current, Authentication auth) {
        return Habilitations.respecteQuatreYeux(auth, current, bc.getCreateur(), bc.getSoumisPar());
    }

    /** Droit de valider ou de rejeter le bon à son étape actuelle, en son nom ou par intérim. */
    public DroitDecision droits(BonCommandeMere bc, Utilisateur u, Authentication auth) {
        EtapeValidation etape = etapeEnAttente(bc);
        if (etape == null) return DroitDecision.AUCUN;
        return DroitDecision.calculer(u, auth, etape.getRole(), peutValider(bc, u, auth),
                () -> interimService.titulairesRemplacesPar(u),
                () -> etape == EtapeValidation.SG && bc.getValideMgPar() != null
                        ? List.of(new DroitDecision.DecisionPassee(bc.getValideMgPar(), bc.getValideMgPour())) : List.of(),
                bc.getCreateur(), bc.getSoumisPar());
    }

    private static EtapeValidation etapeEnAttente(BonCommandeMere bc) {
        return bc.getStatut() == StatutBonCommande.EN_ATTENTE_VALIDATION ? bc.getEtapeValidation() : null;
    }

    /** Étapes tenues par les personnes que l'utilisateur remplace aujourd'hui. */
    public List<EtapeValidation> etapesParInterim(Utilisateur u) {
        List<Utilisateur> titulaires = interimService.titulairesRemplacesPar(u);
        return Arrays.stream(EtapeValidation.values())
                .filter(e -> titulaires.stream().anyMatch(t -> Habilitations.compteARole(t, e.getRole()))).toList();
    }

    /** Lecture par intérim : bon qui attend une personne remplacée, ou que l'intérimaire a décidé. */
    public boolean consulteParInterim(BonCommandeMere bc, Utilisateur u) {
        EtapeValidation etape = etapeEnAttente(bc);
        return etape != null && etapesParInterim(u).contains(etape)
                || bc.getValideMgPour() != null && Habilitations.estLaMemePersonne(bc.getValideMgPar(), u)
                || bc.getValideSgPour() != null && Habilitations.estLaMemePersonne(bc.getValideSgPar(), u)
                || bc.getRejetePour() != null && Habilitations.estLaMemePersonne(bc.getRejetePar(), u);
    }

    /**
     * Bons à décider par intérim, les plus anciennes soumissions d'abord.
     *
     * @param titulaire seulement au nom de cette personne ; {@code null} : de toutes celles remplacées
     */
    public List<BonCommandeMere> aDeciderParInterim(Utilisateur u, Authentication auth, Utilisateur titulaire) {
        if (etapesParInterim(u).isEmpty()) return List.of();
        return bonCommandeMereRepo.findByStatutOrderByDateSoumissionAsc(StatutBonCommande.EN_ATTENTE_VALIDATION).stream()
                .filter(bc -> droits(bc, u, auth).parInterimDe(titulaire)).toList();
    }

    /** Bons que cette personne peut décider, en son nom ou par intérim, les plus anciennes soumissions d'abord. */
    public List<BonCommandeMere> aDecider(Utilisateur u, Authentication auth) {
        return bonCommandeMereRepo.findByStatutOrderByDateSoumissionAsc(StatutBonCommande.EN_ATTENTE_VALIDATION).stream()
                .filter(bc -> droits(bc, u, auth).autorise()).toList();
    }

    /**
     * Refuse la décision, avec la raison : étape ou rôle, ou bien bon saisi par la même personne.
     *
     * @return personne remplacée ; {@code null} si la décision est prise en son nom
     */
    private Utilisateur exigerDroitDeDecision(BonCommandeMere bc, Utilisateur current, Authentication auth,
                                              Integer titulaireId, String verbe) {
        DroitDecision droits = droits(bc, current, auth);
        if (droits.autorise()) {
            try {
                return droits.titulaireChoisi(titulaireId);
            } catch (IllegalArgumentException e) {
                throw new WorkflowException(e.getMessage());
            }
        }
        if (droits.dejaDecide()) throw new WorkflowException(DroitDecision.MESSAGE_DEJA_DECIDE);
        if (!aLeRoleDeLEtape(bc, auth)) {
            throw new WorkflowException("Ce bon de commande ne peut pas être " + verbe + " par vous.");
        }
        throw new WorkflowException("Vous avez créé ou soumis ce bon de commande : une autre personne doit le "
                + ("validé".equals(verbe) ? "valider." : "rejeter."));
    }

    // ── Saisie ───────────────────────────────────────────────────────────────

    /**
     * Reste à commander de chaque ligne de demande du bon (par identifiant de ligne de demande),
     * sans compter le bon lui-même : au-delà, la quantité saisie est du réapprovisionnement de stock.
     */
    public Map<Integer, Double> restesACommander(BonCommandeMere bc) {
        Map<Integer, Double> restes = new HashMap<>();
        for (BonCommandeFille ligne : bc.getLignes()) {
            DemandeFille df = ligne.getDemandeFille();
            if (df != null) restes.computeIfAbsent(df.getId(), id -> besoinAchatService.resteACommander(df, bc.getId()));
        }
        return restes;
    }

    /**
     * Lignes du bon telles qu'on les saisit : le surplus mis en stock, enregistré sur une ligne à part
     * (voir {@link #separerSurplus}), est réuni à la ligne de demande (10 + 5 → 15). Seules des lignes
     * identiques pour le fournisseur sont réunies, et seulement si le besoin de la demande est couvert :
     * l'enregistrement redonne alors les mêmes quantités. Les lignes du bon ne sont pas modifiées.
     *
     * @param restes résultat de {@link #restesACommander}
     */
    public static List<BonCommandeFille> lignesPourSaisie(BonCommandeMere bc, Map<Integer, Double> restes) {
        List<BonCommandeFille> resultat = new ArrayList<>(bc.getLignes());
        for (LigneImprimee groupe : LigneImprimee.regrouper(bc.getLignes())) {
            List<BonCommandeFille> horsDemande = groupe.details().stream()
                    .filter(l -> l.getDemandeFille() == null).toList();
            BonCommandeFille liee = groupe.details().stream()
                    .filter(l -> l.getDemandeFille() != null && accepteSurplus(l, bc, restes))
                    .findFirst().orElse(null);
            if (horsDemande.isEmpty() || liee == null) continue;

            BigDecimal total = BigDecimal.valueOf(liee.getQuantiteCommandee());
            for (BonCommandeFille l : horsDemande) total = total.add(BigDecimal.valueOf(l.getQuantiteCommandee()));
            BonCommandeFille reunie = copier(liee, total.doubleValue());
            reunie.setDemandeFille(liee.getDemandeFille());
            resultat.replaceAll(l -> l == liee ? reunie : l);
            resultat.removeIf(l -> horsDemande.stream().anyMatch(h -> h == l));
        }
        return resultat;
    }

    /** Besoin couvert par cette ligne, et ligne de demande présente une seule fois dans le bon. */
    private static boolean accepteSurplus(BonCommandeFille ligne, BonCommandeMere bc, Map<Integer, Double> restes) {
        int id = ligne.getDemandeFille().getId();
        double reste = restes.getOrDefault(id, 0.0);
        return reste > TOLERANCE && ligne.getQuantiteCommandee() >= reste - TOLERANCE
                && bc.getLignes().stream()
                    .filter(l -> l.getDemandeFille() != null && l.getDemandeFille().getId() == id).count() == 1;
    }

    /** Crée le bon en brouillon, ou enregistre les modifications d'un brouillon existant. */
    @Transactional
    public BonCommandeMere enregistrer(SaisieBonCommande saisie, Utilisateur current, Authentication auth) {
        if (!peutCreer(auth)) {
            throw new WorkflowException("Vous ne pouvez pas créer de bon de commande.");
        }

        // ── 1. Contrôles ──
        BonCommandeMere bc = null;
        if (saisie.id() != null && !saisie.id().isBlank()) {
            bc = charger(saisie.id());
            if (!peutModifier(bc, auth)) {
                throw new WorkflowException("Ce bon de commande ne peut plus être modifié.");
            }
        }
        Fournisseur fournisseur = lireFournisseur(saisie.fournisseurId());
        LocalDateTime dateLivraison = lireDate(saisie.dateLivraisonPrevue());
        double tauxRemise = lireTaux(saisie.tauxRemise(), "remise");
        double tauxTVA = lireTaux(saisie.tauxTVA(), "TVA");
        Devise devise;
        try {
            devise = deviseService.lireDevise(saisie.deviseId());
        } catch (IllegalArgumentException e) {
            throw new WorkflowException(e.getMessage());
        }
        String codeDevise = devise == null || devise.getAcronyme() == null ? Devise.CODE_REFERENCE : devise.getAcronyme();
        List<BonCommandeFille> lignes = lireLignes(saisie.lignes(), saisie.id(), codeDevise);

        // ── 2. Écritures ──
        if (bc == null) {
            bc = new BonCommandeMere();
            bc.setId(idGenerator);
            bc.setNumero(idGenerator.generateNumeroBC());
            bc.setDateCreation(LocalDateTime.now());
            bc.setCreateur(current);
            bc.setStatut(StatutBonCommande.BROUILLON);
        }
        bc.setFournisseur(fournisseur);
        // Adresse et contact du fournisseur au moment de la saisie
        bc.setAdresseFournisseur(adresseFournisseurService.getAdresseActuel(fournisseur.getId()).orElse(null));
        bc.setResponsableFournisseur(responsableFournisseurService.getResponsableActuel(fournisseur.getId()).orElse(null));
        bc.setReferenceFournisseur(nettoyer(saisie.referenceFournisseur()));
        bc.setDateLivraisonPrevue(dateLivraison);
        bc.setLieuLivraison(nettoyer(saisie.lieuLivraison()));
        bc.setModalitePaiement(nettoyer(saisie.modalitePaiement()));
        bc.setReferenceApprobation(nettoyer(saisie.referenceApprobation()));
        bc.setDescription(nettoyer(saisie.description()));
        // Cours du jour recopié à chaque enregistrement du brouillon, figé une fois le bon soumis
        bc.appliquerDevise(devise, LocalDateTime.now());

        double montantHT = lignes.stream().mapToDouble(BonCommandeFille::getMontantHT).sum();
        double montantHTRemise = montantHT * (1 - tauxRemise / 100);
        bc.setMontantHT(montantHT);
        bc.setRemise(tauxRemise);
        bc.setTauxTVA(tauxTVA);
        bc.setMontantTTC(montantHTRemise * (1 + tauxTVA / 100));

        // Les lignes sont remplacées en bloc (orphanRemoval supprime les anciennes)
        bc.getLignes().clear();
        for (BonCommandeFille ligne : lignes) {
            ligne.setBonCommandeMere(bc);
            bc.getLignes().add(ligne);
        }
        return bonCommandeMereRepo.save(bc);
    }

    // ── Circuit de validation ────────────────────────────────────────────────

    /** Le créateur envoie le brouillon à la validation des Moyens Généraux. */
    @Transactional
    public void soumettre(String id, Utilisateur current, Authentication auth) {
        BonCommandeMere bc = charger(id);
        if (!peutSoumettre(bc, auth)) {
            throw new WorkflowException("Ce bon de commande ne peut pas être soumis par vous.");
        }
        if (bc.getLignes().isEmpty()) {
            throw new WorkflowException("Impossible de soumettre un bon de commande sans ligne.");
        }
        if (bc.getFournisseur() == null) {
            throw new WorkflowException("Choisissez le fournisseur avant de soumettre le bon de commande.");
        }

        // Cours officiel du jour, figé à partir d'ici
        coursOfficielService.figer(bc);

        bc.setStatut(StatutBonCommande.EN_ATTENTE_VALIDATION);
        bc.setEtapeValidation(EtapeValidation.MG);
        bc.setSoumisPar(current);
        bc.setDateSoumission(LocalDateTime.now());
        // Nouvelle soumission : les validations et le rejet précédents ne valent plus
        bc.setValideMgPar(null);
        bc.setValideMgPour(null);
        bc.setDateValidationMg(null);
        bc.setValideSgPar(null);
        bc.setValideSgPour(null);
        bc.setDateValidationSg(null);
        bc.setMotifRejet(null);
        bc.setRejetePar(null);
        bc.setRejetePour(null);
        bonCommandeMereRepo.save(bc);
    }

    /**
     * Valide l'étape en cours ; renvoie le message de confirmation.
     *
     * @param titulaireId personne remplacée, si l'utilisateur décide par intérim
     */
    @Transactional
    public String valider(String id, Utilisateur current, Authentication auth, Integer titulaireId) {
        BonCommandeMere bc = verrouiller(id);
        Utilisateur titulaire = exigerDroitDeDecision(bc, current, auth, titulaireId, "validé");

        String message;
        if (bc.getEtapeValidation() == EtapeValidation.MG) {
            bc.setValideMgPar(current);
            bc.setValideMgPour(titulaire);
            bc.setDateValidationMg(LocalDateTime.now());
            bc.setEtapeValidation(EtapeValidation.SG);
            message = "Bon de commande validé par les Moyens Généraux, transmis au S.G.";
        } else {
            bc.setValideSgPar(current);
            bc.setValideSgPour(titulaire);
            bc.setDateValidationSg(LocalDateTime.now());
            bc.setEtapeValidation(null);
            bc.setStatut(StatutBonCommande.VALIDE);
            message = "Bon de commande validé par le S.G.";
        }
        bonCommandeMereRepo.save(bc);
        return message;
    }

    /** Rejette le bon à l'étape en cours : il revient en brouillon avec le motif. */
    @Transactional
    public void rejeter(String id, Utilisateur current, Authentication auth, String motif, Integer titulaireId) {
        BonCommandeMere bc = verrouiller(id);
        Utilisateur titulaire = exigerDroitDeDecision(bc, current, auth, titulaireId, "rejeté");
        if (motif == null || motif.isBlank()) {
            throw new WorkflowException("Le motif est obligatoire pour rejeter un bon de commande.");
        }

        bc.setStatut(StatutBonCommande.BROUILLON);
        bc.setEtapeValidation(null);
        bc.setMotifRejet(motif.trim());
        bc.setRejetePar(current);
        bc.setRejetePour(titulaire);
        bonCommandeMereRepo.save(bc);
    }

    /** Le créateur abandonne un brouillon. */
    @Transactional
    public void annuler(String id, Authentication auth) {
        BonCommandeMere bc = charger(id);
        if (!peutSoumettre(bc, auth)) {
            throw new WorkflowException("Ce bon de commande ne peut pas être annulé par vous.");
        }
        bc.setStatut(StatutBonCommande.ANNULE);
        bonCommandeMereRepo.save(bc);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /** Le titulaire et son intérimaire peuvent décider en même temps : la seconde décision voit la première. */
    private BonCommandeMere verrouiller(String id) {
        return bonCommandeMereRepo.verrouiller(id)
                .orElseThrow(() -> new WorkflowException("Bon de commande introuvable."));
    }

    private BonCommandeMere charger(String id) {
        return bonCommandeMereRepo.findById(id)
                .orElseThrow(() -> new WorkflowException("Bon de commande introuvable."));
    }

    private Fournisseur lireFournisseur(String fournisseurId) {
        if (fournisseurId == null || fournisseurId.isBlank()) {
            throw new WorkflowException("Le fournisseur est obligatoire.");
        }
        try {
            return fournisseurService.getFournisseurById(Integer.parseInt(fournisseurId.trim()))
                    .orElseThrow(() -> new WorkflowException("Fournisseur introuvable."));
        } catch (NumberFormatException e) {
            throw new WorkflowException("Fournisseur invalide.");
        }
    }

    /** Date de livraison facultative. */
    private static LocalDateTime lireDate(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date.trim()).atStartOfDay();
        } catch (DateTimeParseException e) {
            throw new WorkflowException("Date de livraison invalide.");
        }
    }

    private static double lireTaux(Double taux, String nom) {
        if (taux == null) return 0;
        if (taux < 0 || taux > 100) {
            throw new WorkflowException("Le taux de " + nom + " doit être compris entre 0 et 100.");
        }
        return taux;
    }

    /**
     * Lignes du formulaire, sans les lignes vides ; au moins une ligne est exigée.
     * Une ligne liée à une ligne de demande prend l'article de la demande ; la quantité au-delà
     * de son reste à commander est mise à part, en réapprovisionnement de stock.
     *
     * @param bcEnCours  identifiant du bon modifié ; {@code null} ou vide pour un nouveau bon
     * @param codeDevise devise du bon : chaque ligne de demande doit être dans cette devise
     */
    private List<BonCommandeFille> lireLignes(List<SaisieBonCommande.Ligne> saisies, String bcEnCours,
                                              String codeDevise) {
        List<BonCommandeFille> lignes = new ArrayList<>();
        // Lignes de ce bon par ligne de demande (une ligne de demande peut être répétée)
        Map<DemandeFille, List<LigneLiee>> parLigneDemande = new LinkedHashMap<>();
        int numero = 0;
        for (SaisieBonCommande.Ligne saisie : saisies == null ? List.<SaisieBonCommande.Ligne>of() : saisies) {
            if (saisie.estVide()) continue;
            numero++;

            if (saisie.designation() == null || saisie.designation().isBlank()) {
                throw new WorkflowException("Ligne " + numero + " : la désignation est obligatoire.");
            }
            double quantite = lireNombre(saisie.quantite(), "Ligne " + numero + " : quantité");
            if (quantite <= 0) {
                throw new WorkflowException("Ligne " + numero + " : la quantité doit être supérieure à 0.");
            }
            double prix = lireNombre(saisie.prixUnitaire(), "Ligne " + numero + " : prix unitaire");

            DemandeFille ligneDemande = lireLigneDemande(saisie.demandeFilleId(), numero);
            Article article = null;
            if (ligneDemande != null) {
                // Un bon ne mélange pas les devises : ses prix viennent des prix de la demande
                String deviseDemande = ligneDemande.getDemandeMere().getCodeDevise();
                if (!deviseDemande.equalsIgnoreCase(codeDevise)) {
                    throw new WorkflowException("Ligne " + numero + " : la demande " + ligneDemande.getDemandeMere().getId()
                            + " est en " + deviseDemande + ", le bon de commande en " + codeDevise
                            + ". Un bon de commande ne regroupe que des lignes de même devise.");
                }
                // L'article est celui de la ligne de demande, quel que soit le code saisi
                article = ligneDemande.getArticle();
            } else if (saisie.codeArticle() != null && !saisie.codeArticle().isBlank()) {
                String code = saisie.codeArticle().trim();
                int n = numero;
                article = articleService.getArticleByCodeArticle(code)
                        .orElseThrow(() -> new WorkflowException("Ligne " + n + " : article introuvable (" + code + ")."));
            }

            BonCommandeFille ligne = new BonCommandeFille();
            ligne.setDesignation(saisie.designation().trim());
            ligne.setArticle(article);
            ligne.setDemandeFille(ligneDemande);
            ligne.setUnite(nettoyer(saisie.unite()));
            ligne.setPrixUnitaireHT(prix);
            fixerQuantite(ligne, quantite);
            lignes.add(ligne);
            if (ligneDemande != null) {
                Double resteAffiche = saisie.resteAffiche() == null || saisie.resteAffiche().isBlank() ? null
                        : lireNombre(saisie.resteAffiche(), "Ligne " + numero + " : reste à commander");
                parLigneDemande.computeIfAbsent(ligneDemande, k -> new ArrayList<>())
                        .add(new LigneLiee(ligne, resteAffiche));
            }
        }
        if (lignes.isEmpty()) {
            throw new WorkflowException("Le bon de commande doit contenir au moins une ligne.");
        }

        // Surplus en fin de bon : à la réception, toutes les demandes sont servies avant le stock
        List<BonCommandeFille> surplus = new ArrayList<>();
        parLigneDemande.forEach((df, liees) -> {
            BonCommandeFille enStock = separerSurplus(df, liees, besoinAchatService.resteACommander(df, bcEnCours));
            if (enStock != null) surplus.add(enStock);
        });
        lignes.addAll(surplus);
        return lignes;
    }

    /** Ligne du bon liée à une demande, avec le reste à commander que l'utilisateur avait sous les yeux. */
    private record LigneLiee(BonCommandeFille ligne, Double resteAffiche) {
    }

    /**
     * Commande au-delà du besoin (ex. 15 pour 10 demandés) : la ligne liée à la demande est ramenée à
     * son reste à commander, et le surplus (5) va sur une ligne identique sans demande. La demande
     * n'est ainsi jamais commandée plus que son besoin, et les deux lignes n'en font qu'une sur le bon
     * imprimé et à la réception ({@link LigneImprimee}).
     *
     * <p>Refusé quand ce serait sans doute une double commande : besoin déjà couvert, ligne de
     * demande répétée dans le bon, ou reste qui a diminué depuis l'ouverture du formulaire.</p>
     *
     * @return la ligne de réapprovisionnement, ou {@code null} sans surplus
     */
    private static BonCommandeFille separerSurplus(DemandeFille df, List<LigneLiee> liees, double reste) {
        double total = liees.stream().mapToDouble(l -> l.ligne().getQuantiteCommandee()).sum();
        if (total <= reste + TOLERANCE) return null;

        String debut = "Demande " + df.getDemandeMere().getId() + ", " + libelle(df) + " : ";
        if (reste <= TOLERANCE) {
            throw new WorkflowException(debut + "il ne reste rien à commander (déjà sorti du stock ou commandé)."
                    + " Pour réapprovisionner le stock, ajoutez une ligne libre.");
        }
        Double resteAffiche = liees.get(0).resteAffiche();
        if (liees.size() > 1 || resteAffiche == null) {
            throw new WorkflowException(debut + formater(total) + " commandé(s), mais il ne reste que "
                    + formater(reste) + " à commander (le reste est déjà sorti du stock ou commandé).");
        }
        if (reste < resteAffiche - TOLERANCE) {
            throw new WorkflowException(debut + "le reste à commander est passé de " + formater(resteAffiche) + " à "
                    + formater(reste) + " pendant la saisie (sortie de stock ou autre bon de commande)."
                    + " Vérifiez la quantité et enregistrez à nouveau.");
        }

        BonCommandeFille liee = liees.get(0).ligne();
        BonCommandeFille surplus = copier(liee,
                BigDecimal.valueOf(total).subtract(BigDecimal.valueOf(reste)).doubleValue());
        fixerQuantite(liee, reste);
        return surplus;
    }

    /** Même ligne pour le fournisseur (article, désignation, unité, prix), sans lien avec une demande. */
    private static BonCommandeFille copier(BonCommandeFille ligne, double quantite) {
        BonCommandeFille copie = new BonCommandeFille();
        copie.setDesignation(ligne.getDesignation());
        copie.setDesignationFournisseur(ligne.getDesignationFournisseur());
        copie.setArticle(ligne.getArticle());
        copie.setUnite(ligne.getUnite());
        copie.setPrixUnitaireHT(ligne.getPrixUnitaireHT());
        fixerQuantite(copie, quantite);
        return copie;
    }

    private static void fixerQuantite(BonCommandeFille ligne, double quantite) {
        ligne.setQuantiteCommandee(quantite);
        ligne.setQuantiteRestante(quantite);
        ligne.setMontantHT(quantite * ligne.getPrixUnitaireHT());
    }

    /**
     * Ligne de demande liée, facultative : elle doit appartenir à une demande de matériel
     * validée et être achetable (mêmes règles que l'écran « Lignes à acheter »).
     */
    private DemandeFille lireLigneDemande(String demandeFilleId, int numero) {
        if (demandeFilleId == null || demandeFilleId.isBlank()) return null;
        DemandeFille df;
        try {
            df = demandeFilleService.getDemandeFilleById(Integer.parseInt(demandeFilleId.trim()));
        } catch (NumberFormatException e) {
            throw new WorkflowException("Ligne " + numero + " : ligne de demande invalide.");
        }
        if (df == null || df.getDemandeMere() == null) {
            throw new WorkflowException("Ligne " + numero + " : ligne de demande introuvable.");
        }
        // Une annulation simultanée de la demande attend la fin de l'enregistrement, et inversement
        demandeMereService.verrouillerEtRelire(df.getDemandeMere());
        if (df.getDemandeMere().getTypeDemande() != TypeDemande.FOURNITURE) {
            throw new WorkflowException("Ligne " + numero + " : la demande " + df.getDemandeMere().getId()
                    + " n'est pas une demande de matériel.");
        }
        if (df.getDemandeMere().getStatut() != StatutDemande.VALIDE || df.getStatut() == StatutDemande.REFUSE
                || df.getTypeApprovisionnement() == DemandeFille.TypeApprovisionnement.STOCK) {
            throw new WorkflowException("Ligne " + numero + " : la ligne de la demande " + df.getDemandeMere().getId()
                    + " n'est pas à acheter (demande non validée, ligne refusée ou servie depuis le stock).");
        }
        return df;
    }

    private static String libelle(DemandeFille df) {
        return df.getArticle() != null
                ? df.getArticle().getCodeArticle() + " - " + df.getArticle().getDesignation()
                : "ligne " + df.getId();
    }

    private static String formater(double quantite) {
        return quantite == Math.rint(quantite) ? String.valueOf((long) quantite) : String.valueOf(quantite);
    }

    private static double lireNombre(String valeur, String nom) {
        if (valeur == null || valeur.isBlank()) {
            throw new WorkflowException(nom + " obligatoire.");
        }
        try {
            double nombre = Double.parseDouble(valeur.trim().replace(" ", "").replace(',', '.'));
            if (nombre < 0 || !Double.isFinite(nombre)) throw new WorkflowException(nom + " invalide.");
            return nombre;
        } catch (NumberFormatException e) {
            throw new WorkflowException(nom + " invalide.");
        }
    }

    /**
     * Texte saisi, sans espaces superflus. Les colonnes texte font 255 caractères : au-delà,
     * l'enregistrement échouerait en base. L'exception annule toute la transaction.
     */
    private static String nettoyer(String valeur) {
        String texte = valeur == null ? "" : valeur.trim();
        if (texte.length() > 255) {
            throw new WorkflowException("Un champ dépasse 255 caractères : « "
                    + texte.substring(0, 30) + "… ». Raccourcissez-le.");
        }
        return texte;
    }
}
