package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.audit.DomaineAudit;
import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.model.audit.JournalExtraction;
import afg.achat.afgApprovAchat.model.audit.TypeExtraction;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.stock.inventaire.Inventaire;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.audit.ControleAudit;
import afg.achat.afgApprovAchat.service.audit.Periode;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeService;
import afg.achat.afgApprovAchat.service.bonlivraison.BonLivraisonMereService;
import afg.achat.afgApprovAchat.service.extraction.*;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDate;
import java.util.List;

/**
 * Extractions de l'audit : listes en Excel, avec les filtres de la page d'où elles partent (mêmes
 * noms de paramètres), et dossier complet d'une demande. Chaque fichier est inscrit au journal
 * avant d'être remis : toute nouvelle extraction passe par {@link #remettre}.
 */
@Controller
@RequiredArgsConstructor
@RequestMapping("/audit/extractions")
public class ExtractionController {

    private static final MediaType EXCEL =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExtractionListeService listes;
    private final DossierDemandeService dossiers;
    private final JournalExtractionService journal;

    // ── Journal ──────────────────────────────────────────────────────────────

    @PreAuthorize("hasAnyRole('AUDIT','ADMIN')")
    @GetMapping
    public String journal(@RequestParam(required = false) String type,
                          @RequestParam(required = false) String auteur,
                          @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "10") int size,
                          HttpServletRequest request, Model model) {
        TypeExtraction filtre = valeur(TypeExtraction.class, type);
        int taille = Math.min(Math.max(size, 5), 100);
        Page<JournalExtraction> lignes = journal.rechercher(filtre, auteur, PageRequest.of(Math.max(page, 0), taille));
        model.addAttribute("lignes", lignes);
        model.addAttribute("types", TypeExtraction.values());
        model.addAttribute("type", filtre == null ? "" : filtre.name());
        model.addAttribute("auteur", auteur == null ? "" : auteur);
        model.addAttribute("size", taille);
        model.addAttribute("urlPagination", PaginationUrl.sansPage(request));
        return "audit/journal-extractions";
    }

    // ── Listes ───────────────────────────────────────────────────────────────

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/demandes")
    public ResponseEntity<byte[]> demandes(@ModelAttribute RechercheDemandeForm f,
                                           @RequestParam(required = false) Integer statut, Authentication auth) {
        return remettre(listes.demandes(f.recherche(), statut, moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/paiements-directs")
    public ResponseEntity<byte[]> paiementsDirects(@ModelAttribute RechercheDemandeForm f,
                                                   @RequestParam(required = false) String statutTransmission,
                                                   Authentication auth) {
        return remettre(listes.paiementsDirects(f.recherche(),
                valeur(DemandeMere.StatutTransmissionFinance.class, statutTransmission), moi(auth)), auth);
    }

    /** Filtres de la page des demandes, sous leurs noms de paramètres. */
    public record RechercheDemandeForm(String num, String demandeur, String type, String typeDemande, String priorite,
                                       String motif,
                                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                       String sort, String dir) {
        ExtractionListeService.RechercheDemande recherche() {
            return new ExtractionListeService.RechercheDemande(num, demandeur, type, typeDemande, priorite, motif,
                    dateFrom, dateTo, sort, dir == null ? "desc" : dir);
        }
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/bons-commande")
    public ResponseEntity<byte[]> bonsCommande(@RequestParam(required = false) String statut,
                                               @RequestParam(defaultValue = "false") boolean aRecevoir,
                                               @RequestParam(required = false) String numero,
                                               @RequestParam(required = false) String fournisseur,
                                               @RequestParam(required = false) String objet,
                                               @RequestParam(required = false) String demande,
                                               @RequestParam(required = false) String article,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                               Authentication auth) {
        // Pas de filtre « à valider par moi » : l'audit ne valide aucune étape
        return remettre(listes.bonsCommande(new BonCommandeService.Recherche(
                valeur(BonCommandeMere.StatutBonCommande.class, statut), false, List.of(), dateFrom, dateTo,
                numero, fournisseur, objet, demande, article, aRecevoir), moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/bons-livraison")
    public ResponseEntity<byte[]> bonsLivraison(@RequestParam(required = false) String numero,
                                                @RequestParam(required = false) String fournisseur,
                                                @RequestParam(required = false) String bonCommande,
                                                @RequestParam(required = false) String article,
                                                @RequestParam(required = false) String devise,
                                                @RequestParam(required = false) String origine,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                                Authentication auth) {
        return remettre(listes.bonsLivraison(new BonLivraisonMereService.Recherche(numero, fournisseur, bonCommande,
                article, entier(devise), valeur(BonLivraisonMereService.Origine.class, origine), dateFrom, dateTo), moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/bons-sortie")
    public ResponseEntity<byte[]> bonsSortie(@RequestParam(required = false) String statut,
                                             @RequestParam(required = false) String numero,
                                             @RequestParam(required = false) String demandeur,
                                             @RequestParam(required = false) String article,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                             Authentication auth) {
        return remettre(listes.bonsSortie(valeur(BonSortieMere.StatutBonSortie.class, statut), dateFrom, dateTo,
                numero, demandeur, article, moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/inventaires")
    public ResponseEntity<byte[]> inventaires(@RequestParam(required = false) String statut,
                                              @RequestParam(required = false) Integer famille,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                                              @RequestParam(required = false) String reference,
                                              Authentication auth) {
        return remettre(listes.inventaires(valeur(Inventaire.Statut.class, statut), famille, du, au, reference, moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/etat-stock")
    public ResponseEntity<byte[]> etatStock(@RequestParam(required = false) String code,
                                            @RequestParam(required = false) String designation,
                                            @RequestParam(required = false) String udm,
                                            @RequestParam(required = false) String etat,
                                            @RequestParam(required = false) String famille,
                                            Authentication auth) {
        return remettre(listes.etatStock(code, designation, udm, etat, entier(famille), moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/articles")
    public ResponseEntity<byte[]> articles(@RequestParam(required = false) String code,
                                           @RequestParam(required = false) String designation,
                                           @RequestParam(required = false) String famille,
                                           @RequestParam(required = false) String udm,
                                           Authentication auth) {
        return remettre(listes.articles(code, designation, famille, udm, moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/fournisseurs")
    public ResponseEntity<byte[]> fournisseurs(@RequestParam(required = false) String nom,
                                               @RequestParam(required = false) String mail,
                                               @RequestParam(required = false) String contact,
                                               Authentication auth) {
        return remettre(listes.fournisseurs(nom, mail, contact, moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/missions")
    public ResponseEntity<byte[]> missions(@RequestParam(required = false) EtapeMission statut, Authentication auth) {
        return remettre(listes.missions(statut, auth, moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/utilisateurs")
    public ResponseEntity<byte[]> utilisateurs(@RequestParam(defaultValue = "") String q,
                                               @RequestParam(required = false) Integer serviceId,
                                               @RequestParam(required = false) Integer roleId,
                                               @RequestParam(defaultValue = "ACTIFS") String statut,
                                               Authentication auth) {
        Boolean actif = switch (statut.toUpperCase()) {
            case "INACTIFS" -> Boolean.FALSE;
            case "TOUS" -> null;
            default -> Boolean.TRUE;
        };
        return remettre(listes.utilisateurs(q, serviceId, roleId, actif, moi(auth)), auth);
    }

    // ── Piste d'audit, connexions, contrôles ─────────────────────────────────

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/piste")
    public ResponseEntity<byte[]> piste(@RequestParam(required = false) String domaine,
                                        @RequestParam(required = false) String auteur,
                                        @RequestParam(required = false) String texte,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                                        Authentication auth) {
        return remettre(listes.piste(valeur(DomaineAudit.class, domaine), auteur, texte, new Periode(du, au), moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/connexions")
    public ResponseEntity<byte[]> connexions(@RequestParam(required = false) String evenement,
                                             @RequestParam(required = false) String texte,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                                             Authentication auth) {
        return remettre(listes.connexions(valeur(EvenementConnexion.class, evenement), texte, new Periode(du, au), moi(auth)), auth);
    }

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/controles")
    public ResponseEntity<byte[]> controles(@RequestParam(required = false) String controle,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                                            Authentication auth) {
        return remettre(listes.controle(valeur(ControleAudit.class, controle), new Periode(du, au), moi(auth)), auth);
    }

    // ── Dossier d'une demande ────────────────────────────────────────────────

    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/demandes/{id}/dossier")
    public ResponseEntity<byte[]> dossier(@PathVariable String id, Authentication auth) {
        return remettre(dossiers.extraire(id, moi(auth), auth), auth);
    }

    // ── Outils ───────────────────────────────────────────────────────────────

    /** Inscrit l'extraction au journal, puis remet le fichier : sans trace, pas de fichier. */
    private ResponseEntity<byte[]> remettre(Extraction e, Authentication auth) {
        journal.enregistrer(e, moi(auth));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(e.nomFichier()).build().toString())
                .contentType(e.nomFichier().endsWith(".zip") ? MediaType.parseMediaType("application/zip") : EXCEL)
                .body(e.contenu());
    }

    @ExceptionHandler(ExtractionImpossibleException.class)
    public String extractionImpossible(ExtractionImpossibleException e, RedirectAttributes ra) {
        ra.addFlashAttribute("ko", HtmlUtils.htmlEscape(e.getMessage()));
        return "redirect:" + e.getType().getPage();
    }

    private static Utilisateur moi(Authentication auth) {
        return (Utilisateur) auth.getPrincipal();
    }

    /** Valeur inconnue ou vide : pas de filtre, comme sur les listes. */
    static <E extends Enum<E>> E valeur(Class<E> type, String texte) {
        if (texte == null || texte.isBlank()) return null;
        try {
            return Enum.valueOf(type, texte.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Integer entier(String texte) {
        if (texte == null || texte.isBlank()) return null;
        try {
            return Integer.valueOf(texte.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
