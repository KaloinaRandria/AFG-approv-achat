package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.bonSortie.BonSortieFille;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieFilleRepo;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieMereRepo;
import afg.achat.afgApprovAchat.service.BonSortieService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.securite.DomaineSortie;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import afg.achat.afgApprovAchat.service.workflow.WorkflowService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Controller
@RequestMapping("/bon-sortie")
@RequiredArgsConstructor
public class BonSortieController {
    /** Préfixe des champs de quantité du formulaire : qte_&lt;id de la ligne de demande&gt;. */
    static final String PREFIXE_QUANTITE = "qte_";

    private final BonSortieService bonSortieService;
    private final DemandeMereService demandeMereService;
    private final BonSortieMereRepo bsMereRepo;
    private final BonSortieFilleRepo bsFilleRepo;
    private final WorkflowService workflowService;
    private final UtilisateurService utilisateurService;
    private final afg.achat.afgApprovAchat.service.SortieAFaireService sortieAFaireService;

    // ── Bons de sortie à faire ──────────────────────────────────────────────
    /**
     * Demandes de matériel validées dont des articles restent à sortir : celles dont le stock est
     * disponible (prêtes) d'abord, puis celles qui attendent une livraison. Chaque service ne voit
     * que ses articles : le matériel informatique pour l'IT, le reste pour les Moyens Généraux.
     */
    @PreAuthorize("hasAnyRole('ADMIN','MOYENS_GENERAUX','IT')")
    @GetMapping("/a-faire")
    public String aFaire(Model model) {
        Set<DomaineSortie> domaines = DomaineSortie.visibles(authentification());
        List<afg.achat.afgApprovAchat.service.SortieAFaireService.DemandeASortir> demandes = sortieAFaireService.demandes(domaines);
        model.addAttribute("domaines", domaines);
        // Bouton « Faire le bon de sortie » : seulement pour qui sort lui-même (pas l'administrateur seul)
        model.addAttribute("peutSortir", !DomaineSortie.geres(authentification()).isEmpty());
        model.addAttribute("pretes", demandes.stream().filter(d -> d.prete()).toList());
        model.addAttribute("enAttente", demandes.stream().filter(d -> !d.prete()).toList());
        return "bonSortie/bs-a-faire";
    }

    // ── Saisie d'un BS (page dédiée, ouverte depuis la demande ou « Bons de sortie à faire ») ──
    /**
     * Écran de saisie du bon de sortie d'une demande : récapitulatif de la demande, lignes restant
     * à sortir avec le stock utilisable, puis confirmation. Après un refus du serveur, la saisie
     * envoyée (flash « saisie ») est réaffichée. Seules les lignes du service de l'utilisateur sont
     * proposées (matériel informatique pour l'IT, le reste pour les Moyens Généraux).
     */
    @PreAuthorize("hasAnyRole('MOYENS_GENERAUX','IT')")
    @GetMapping("/nouveau")
    public String nouveauBonSortie(@RequestParam(name = "demande") String idDemande,
                                   Model model, RedirectAttributes redirectAttributes) {
        DemandeMere demande = demandeMereService.getDemandeMereById(idDemande).orElse(null);
        String refus = refusCreation(demande);
        if (refus != null) {
            redirectAttributes.addFlashAttribute("ko", refus);
            return demande == null ? "redirect:/bon-sortie/a-faire" : "redirect:/demande/fiche/" + idDemande;
        }

        Set<DomaineSortie> domaines = DomaineSortie.geres(authentification());
        List<afg.achat.afgApprovAchat.DTO.LigneRestanteDTO> toutes = bonSortieService.lignesASortir(demande);
        List<afg.achat.afgApprovAchat.DTO.LigneRestanteDTO> lignes = toutes.stream()
                .filter(l -> DomaineSortie.concerne(l.getDemandeFille(), domaines))
                .toList();
        if (lignes.isEmpty()) {
            redirectAttributes.addFlashAttribute("ko", toutes.isEmpty()
                    ? "Tous les articles de la demande " + idDemande + " sont déjà sortis."
                    : "Les articles qui restent à sortir sur la demande " + idDemande
                      + " ne sont pas de votre ressort : leur sortie est faite par " + autresServices(domaines) + ".");
            return "redirect:/demande/fiche/" + idDemande;
        }
        // Lignes restantes sorties par un autre service (demande mixte) : simplement signalées
        model.addAttribute("nbLignesAutresServices", toutes.size() - lignes.size());
        model.addAttribute("autresServices", autresServices(domaines));

        model.addAttribute("demande", demande);
        model.addAttribute("lignes", lignes);
        model.addAttribute("bonsSortie", bonSortieService.getBonSortieByDemande(demande));
        model.addAttribute("nbSortables", lignes.stream().filter(l -> l.getStockDisponible() > 0).count());
        if (!model.containsAttribute("saisie")) {
            model.addAttribute("saisie", Map.of());
        }
        return "bonSortie/bs-saisie";
    }

    private static org.springframework.security.core.Authentication authentification() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    /** Services qui sortent les articles que l'utilisateur ne sort pas : « IT », « Moyens Généraux ». */
    private static String autresServices(Set<DomaineSortie> domaines) {
        return java.util.Arrays.stream(DomaineSortie.values())
                .filter(d -> !domaines.contains(d))
                .map(DomaineSortie::getLibelle)
                .collect(java.util.stream.Collectors.joining(" et "));
    }

    /** Motif empêchant de faire un bon de sortie sur la demande ; {@code null} si c'est possible. */
    private static String refusCreation(DemandeMere demande) {
        if (demande == null) return "Demande introuvable.";
        if (demande.getStatut() != StatutDemande.VALIDE) {
            return "Un bon de sortie ne peut être créé que sur une demande validée.";
        }
        if (!demande.getTypeDemandeEffectif().isArticlesEnStock()) {
            return "Un bon de sortie ne concerne que les demandes de matériel (articles en stock).";
        }
        if (demande.getEtatLivraison() == DemandeMere.EtatLivraison.SOLDEE) {
            return "La demande " + demande.getId() + " est soldée : tous ses articles sont sortis.";
        }
        return null;
    }

    // Même condition que l'accès à la page de saisie (rôle MG ou IT) ; le service refuse les lignes
    // d'un autre service
    @PreAuthorize("hasAnyRole('MOYENS_GENERAUX','IT')")
    @PostMapping("/creer/{idDemande}")
    public String creerBonSortie(@PathVariable String idDemande,
                                 @RequestParam(name = "commentaire", required = false) String commentaire,
                                 @RequestParam Map<String, String> parametres,
                                 RedirectAttributes redirectAttributes) {
        String saisieBs = "redirect:/bon-sortie/nouveau?demande=" + idDemande;
        try {
            Utilisateur mg = (Utilisateur) SecurityContextHolder
                    .getContext().getAuthentication().getPrincipal();

            DemandeMere demande = demandeMereService.getDemandeMereById(idDemande).orElse(null);
            String refus = refusCreation(demande);
            if (refus != null) {
                redirectAttributes.addFlashAttribute("ko", refus);
                return demande == null ? "redirect:/bon-sortie/a-faire" : "redirect:/demande/fiche/" + idDemande;
            }

            // Quantités envoyées sous la forme qte_<id de la ligne de demande> : chaque
            // quantité reste attachée à sa ligne, même si des champs ne sont pas envoyés
            // (lignes sans stock, champ désactivé).
            Map<Integer, Double> quantitesParLigne = new LinkedHashMap<>();
            for (Map.Entry<String, String> p : parametres.entrySet()) {
                if (!p.getKey().startsWith(PREFIXE_QUANTITE)) continue;
                String valeur = p.getValue() == null ? "" : p.getValue().trim().replace(',', '.');
                if (valeur.isEmpty()) continue;
                try {
                    quantitesParLigne.put(Integer.parseInt(p.getKey().substring(PREFIXE_QUANTITE.length())),
                            Double.parseDouble(valeur));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Quantité invalide : " + p.getValue());
                }
            }

            // Création + confirmation en une seule transaction : tout ou rien
            BonSortieMere bs = bonSortieService.creerEtConfirmer(demande, mg, commentaire, quantitesParLigne,
                    DomaineSortie.geres(authentification()));

            redirectAttributes.addFlashAttribute("ok",
                    "Bon de sortie " + bs.getNumeroBs() + " créé et confirmé : le stock a été déstocké.");
            return "redirect:/bon-sortie/" + bs.getId();

        } catch (IllegalArgumentException | IllegalStateException e) {
            // Retour sur la saisie, avec les quantités et le commentaire envoyés
            Map<String, String> saisie = new LinkedHashMap<>();
            parametres.forEach((cle, valeur) -> {
                if (cle.startsWith(PREFIXE_QUANTITE) || "commentaire".equals(cle)) saisie.put(cle, valeur);
            });
            redirectAttributes.addFlashAttribute("saisie", saisie);
            redirectAttributes.addFlashAttribute("ko", e.getMessage());
            return saisieBs;
        }
    }

    // ── Annuler un BS confirmé (remise en stock) ────────────────────────────
    // Mêmes droits que la création (articles du service de l'utilisateur) ; le motif est obligatoire
    @PreAuthorize("hasAnyRole('MOYENS_GENERAUX','IT')")
    @PostMapping("/{id}/annuler")
    public String annulerBonSortie(@PathVariable("id") int id,
                                   @RequestParam(name = "motif", required = false) String motif,
                                   RedirectAttributes redirectAttributes) {
        try {
            Utilisateur auteur = (Utilisateur) SecurityContextHolder
                    .getContext().getAuthentication().getPrincipal();
            BonSortieMere bs = bonSortieService.annulerBonSortie(id, auteur, motif,
                    DomaineSortie.geres(authentification()));
            redirectAttributes.addFlashAttribute("ok",
                    "Bon de sortie " + bs.getNumeroBs() + " annulé : les quantités sont remises en stock.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("ko", e.getMessage());
        }
        return "redirect:/bon-sortie/" + id;
    }

    // ── Liste des bons de sortie (Moyens Généraux, IT : ceux de leurs articles) ──
    @PreAuthorize("hasAnyRole('ADMIN','MOYENS_GENERAUX','IT','AUDIT')")
    @GetMapping("/list")
    public String listeBonsSortie(@RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "10") int size,
                                  @RequestParam(required = false) String statut,
                                  @RequestParam(required = false) String numero,
                                  @RequestParam(required = false) String demandeur,
                                  @RequestParam(required = false) String article,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                  HttpServletRequest request,
                                  Model model) {
        BonSortieMere.StatutBonSortie statutFiltre = null;
        if (statut != null && !statut.isBlank()) {
            try {
                statutFiltre = BonSortieMere.StatutBonSortie.valueOf(statut.trim().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                // statut inconnu : pas de filtre
            }
        }
        int taille = Math.min(Math.max(size, 5), 100);

        Page<BonSortieMere> bons = bonSortieService.rechercher(statutFiltre, dateFrom, dateTo,
                numero, demandeur, article, DomaineSortie.visibles(authentification()),
                PageRequest.of(Math.max(page, 0), taille));

        model.addAttribute("bons", bons);
        model.addAttribute("totaux", bonSortieService.totauxParBon(bons.getContent()));
        model.addAttribute("statuts", BonSortieService.STATUTS_LISTE);
        model.addAttribute("statut", statutFiltre == null || !BonSortieService.STATUTS_LISTE.contains(statutFiltre)
                ? "" : statutFiltre.name());
        model.addAttribute("numero", numero == null ? "" : numero);
        model.addAttribute("demandeur", demandeur == null ? "" : demandeur);
        model.addAttribute("article", article == null ? "" : article);
        model.addAttribute("dateFrom", dateFrom);
        model.addAttribute("dateTo", dateTo);
        model.addAttribute("size", taille);
        model.addAttribute("urlPagination", PaginationUrl.sansPage(request));
        return "bonSortie/bs-liste";
    }

    // ── Fiche d'un BS (impression / aperçu) ─────────────────────────────────
    @GetMapping("/{id}")
    public String ficheBonSortie(@PathVariable("id") int id, Model model,
                                 RedirectAttributes redirectAttributes) {
        BonSortieMere bs = bsMereRepo.findById(id).orElse(null);
        if (bs == null) {
            redirectAttributes.addFlashAttribute("ko", "Bon de sortie introuvable.");
            return "redirect:/demande/list";
        }

        // Même règle de consultation que la fiche de la demande liée
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Utilisateur current = utilisateurService.getUtilisateurByMail(
                ((Utilisateur) auth.getPrincipal()).getMail());
        Set<DomaineSortie> domaines = DomaineSortie.geres(auth);
        if (bs.getDemandeMere() == null
                || !workflowService.aAccesDemande(bs.getDemandeMere(), current, auth)) {
            redirectAttributes.addFlashAttribute("ko", "Accès refusé à ce bon de sortie.");
            return "redirect:/demande/list";
        }

        List<BonSortieFille> lignes = bsFilleRepo.findByBonSortieMere(bs);

        double totalBs = lignes.stream()
                .mapToDouble(BonSortieFille::getMontantTotal)
                .sum();

        model.addAttribute("bs", bs);
        model.addAttribute("lignes", lignes);
        model.addAttribute("totalBs", totalBs);
        // Annuler : bon confirmé dont tous les articles sont du service de l'utilisateur
        model.addAttribute("peutAnnuler", bs.getStatut() == BonSortieMere.StatutBonSortie.CONFIRME
                && !lignes.isEmpty()
                && lignes.stream().allMatch(l -> domaines.contains(DomaineSortie.de(l.getArticle()))));
        model.addAttribute("peutVoirListe", !DomaineSortie.visibles(auth).isEmpty());

        return "bonSortie/bs-fiche";
    }
}
