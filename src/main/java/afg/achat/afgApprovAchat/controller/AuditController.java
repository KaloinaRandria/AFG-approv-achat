package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.audit.DomaineAudit;
import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.service.audit.ControleAudit;
import afg.achat.afgApprovAchat.service.audit.ControleAuditService;
import afg.achat.afgApprovAchat.service.audit.JournalConnexionService;
import afg.achat.afgApprovAchat.service.audit.Periode;
import afg.achat.afgApprovAchat.service.audit.PisteAuditService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.EnumSet;

import static afg.achat.afgApprovAchat.controller.ExtractionController.valeur;

/**
 * Écrans de l'audit, en lecture : piste d'audit, connexions et contrôles automatiques. Leurs filtres
 * sont repris par {@link ExtractionController} : un filtre ajouté ici est à y reporter.
 *
 * <p>Les contrôles sont réservés à l'audit : l'administrateur fait partie des personnes contrôlées.</p>
 */
@Controller
@RequiredArgsConstructor
@RequestMapping("/audit")
public class AuditController {

    private final PisteAuditService piste;
    private final JournalConnexionService connexions;
    private final ControleAuditService controles;

    @PreAuthorize("hasAnyRole('AUDIT','ADMIN')")
    @GetMapping("/piste")
    public String piste(@RequestParam(required = false) String domaine,
                        @RequestParam(required = false) String auteur,
                        @RequestParam(required = false) String texte,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "20") int size,
                        HttpServletRequest request, Model model) {
        DomaineAudit filtre = valeur(DomaineAudit.class, domaine);
        Pageable pageable = pageable(page, size);
        model.addAttribute("lignes", piste.rechercher(filtre, auteur, texte, new Periode(du, au), pageable));
        // Les connexions ont leur propre journal
        model.addAttribute("domaines", EnumSet.complementOf(EnumSet.of(DomaineAudit.CONNEXION)));
        model.addAttribute("domaine", filtre == null ? "" : filtre.name());
        model.addAttribute("auteur", auteur == null ? "" : auteur);
        model.addAttribute("texte", texte == null ? "" : texte);
        communs(du, au, pageable, request, model);
        return "audit/piste-audit";
    }

    @PreAuthorize("hasAnyRole('AUDIT','ADMIN')")
    @GetMapping("/connexions")
    public String connexions(@RequestParam(required = false) String evenement,
                             @RequestParam(required = false) String texte,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                             @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "20") int size,
                             HttpServletRequest request, Model model) {
        EvenementConnexion filtre = valeur(EvenementConnexion.class, evenement);
        Pageable pageable = pageable(page, size);
        model.addAttribute("lignes", connexions.rechercher(filtre, texte, new Periode(du, au), pageable));
        model.addAttribute("evenements", EvenementConnexion.values());
        model.addAttribute("evenement", filtre == null ? "" : filtre.name());
        model.addAttribute("texte", texte == null ? "" : texte);
        communs(du, au, pageable, request, model);
        return "audit/journal-connexions";
    }

    /** Tous les contrôles avec leur nombre de constats ou, si {@code controle} est donné, ses constats. */
    @PreAuthorize("hasRole('AUDIT')")
    @GetMapping("/controles")
    public String controles(@RequestParam(required = false) String controle,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                            @RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "20") int size,
                            HttpServletRequest request, Model model) {
        ControleAudit choisi = valeur(ControleAudit.class, controle);
        Pageable pageable = pageable(page, size);
        communs(du, au, pageable, request, model);
        if (choisi == null) {
            model.addAttribute("nombres", controles.compter(new Periode(du, au)));
            return "audit/controles";
        }
        model.addAttribute("controle", choisi);
        model.addAttribute("lignes", controles.rechercher(choisi, new Periode(du, au), pageable));
        return "audit/controle-constats";
    }

    private static Pageable pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 5), 100));
    }

    private static void communs(LocalDate du, LocalDate au, Pageable pageable, HttpServletRequest request, Model model) {
        model.addAttribute("du", du);
        model.addAttribute("au", au);
        model.addAttribute("size", pageable.getPageSize());
        model.addAttribute("urlPagination", PaginationUrl.sansPage(request));
    }
}
