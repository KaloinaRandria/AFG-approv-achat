package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.interim.Interim;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.interim.InterimRappelService;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Intérim des validations : « Mon intérim » (ouvert à tous) et la gestion de tous les intérims (IT,
 * lecture pour l'audit). Les droits d'action sont contrôlés dans {@link InterimService}.
 */
@Controller
@RequestMapping("/interim")
@RequiredArgsConstructor
public class InterimController {

    private final InterimService interimService;
    private final InterimRappelService interimRappelService;
    private final UtilisateurService utilisateurService;

    // ── Écrans ───────────────────────────────────────────────────────────────

    @GetMapping
    public String monInterim(Model model) {
        Utilisateur moi = connecte();
        List<Interim> interims = interimService.concernant(moi);
        List<String> droits = interimService.droitsTransmis(moi);
        model.addAttribute("interims", interims);
        model.addAttribute("droits", droits);
        model.addAttribute("peutDeclarer", !droits.isEmpty() && !Habilitations.estAudit(auth()));
        model.addAttribute("moi", moi);
        model.addAttribute("interimsEnCours", interimService.assuresPar(moi));
        communs(model, interims, moi, false);
        return "interim/mon-interim";
    }

    @PreAuthorize("hasAnyRole('ADMIN','IT','AUDIT')")
    @GetMapping("/gestion")
    public String gestion(@RequestParam(required = false) String etat,
                          @RequestParam(required = false) String texte,
                          @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "20") int size,
                          HttpServletRequest request, Model model) {
        Utilisateur moi = connecte();
        Interim.Etat filtre = Arrays.stream(Interim.Etat.values())
                .filter(e -> e.name().equals(etat)).findFirst().orElse(null);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 5), 100),
                Sort.by(Sort.Direction.DESC, "dateDebut", "id"));
        Page<Interim> lignes = interimService.rechercher(filtre, texte, pageable);
        List<Interim> enAttente = interimService.enAttente();

        Map<Integer, List<String>> droits = new HashMap<>();
        Map<Integer, Boolean> decidables = new HashMap<>();
        for (Interim i : enAttente) {
            droits.put(i.getId(), interimService.droitsTransmis(i.getTitulaire()));
            decidables.put(i.getId(), interimService.peutDecider(i, moi, auth()));
        }
        model.addAttribute("enAttente", enAttente);
        model.addAttribute("droits", droits);
        model.addAttribute("decidables", decidables);
        model.addAttribute("lignes", lignes);
        model.addAttribute("etats", Interim.Etat.values());
        model.addAttribute("etat", filtre == null ? "" : filtre.name());
        model.addAttribute("texte", texte == null ? "" : texte);
        model.addAttribute("size", pageable.getPageSize());
        model.addAttribute("urlPagination", PaginationUrl.sansPage(request));
        model.addAttribute("peutDeclarer", InterimService.peutDeclarerPourAutrui(auth()));
        communs(model, Stream.concat(enAttente.stream(), lignes.stream()).toList(), moi, true);
        return "interim/interim-gestion";
    }

    /** @param gestion écran de gestion : le retour des actions s'y fait */
    private void communs(Model model, List<Interim> interims, Utilisateur moi, boolean gestion) {
        Map<Integer, Boolean> revocables = new HashMap<>();
        interims.forEach(i -> revocables.put(i.getId(), interimService.peutRevoquer(i, moi, auth())));
        model.addAttribute("revocables", revocables);
        model.addAttribute("aujourdhui", InterimService.aujourdhui());
        model.addAttribute("dureeMaxJours", interimService.getDureeMaxJours());
        model.addAttribute("gestion", gestion);
        if (Boolean.TRUE.equals(model.getAttribute("peutDeclarer"))) {
            model.addAttribute("personnes", utilisateurService.getUtilisateursActifs());
        }
    }

    // ── Actions ──────────────────────────────────────────────────────────────

    @PostMapping("/declarer")
    public String declarer(@RequestParam(required = false) Integer titulaireId,
                           @RequestParam(required = false) Integer interimaireId,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
                           @RequestParam(required = false) String motif,
                           @RequestParam(defaultValue = "false") boolean gestion,
                           RedirectAttributes ra) {
        return executer(ra, gestion, () -> {
            // Depuis la gestion, un titulaire oublié ne doit pas devenir l'auteur de la saisie
            if (gestion && titulaireId == null) throw new IllegalArgumentException("Choisissez la personne remplacée.");
            interimService.declarer(titulaireId, interimaireId, dateDebut, dateFin, motif, connecte(), auth());
            return "Intérim déclaré : il prendra effet après l'accord d'un valideur ("
                    + Habilitations.libelle(Habilitations.roleChecker(Habilitations.IT)) + ").";
        });
    }

    @PostMapping("/{id}/valider")
    public String valider(@PathVariable int id, RedirectAttributes ra) {
        return executer(ra, true, () -> {
            interimService.valider(id, connecte(), auth());
            interimRappelService.apresValidation(id);
            return "Intérim validé.";
        });
    }

    @PostMapping("/{id}/refuser")
    public String refuser(@PathVariable int id, @RequestParam(required = false) String motif, RedirectAttributes ra) {
        return executer(ra, true, () -> {
            interimService.refuser(id, connecte(), auth(), motif);
            return "Intérim refusé.";
        });
    }

    @PostMapping("/{id}/revoquer")
    public String revoquer(@PathVariable int id, @RequestParam(required = false) String motif,
                           @RequestParam(defaultValue = "false") boolean gestion, RedirectAttributes ra) {
        return executer(ra, gestion, () -> {
            interimService.revoquer(id, connecte(), auth(), motif);
            return "L'intérim a pris fin.";
        });
    }

    // ── Utilitaires ──────────────────────────────────────────────────────────

    /** Exécute l'action, affiche son message (ok) ou l'erreur (ko), puis revient à l'écran d'origine. */
    private static String executer(RedirectAttributes ra, boolean gestion, Supplier<String> action) {
        try {
            ra.addFlashAttribute("ok", action.get());
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
        }
        // L'écran de gestion est réservé : un titulaire qui forcerait le paramètre revient au sien
        Authentication auth = auth();
        boolean ouvert = Habilitations.estAdmin(auth) || Habilitations.aRole(auth, Habilitations.IT);
        return gestion && ouvert ? "redirect:/interim/gestion" : "redirect:/interim";
    }

    private static Authentication auth() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    private Utilisateur connecte() {
        Utilisateur principal = (Utilisateur) auth().getPrincipal();
        return utilisateurService.getUtilisateurByMail(principal.getMail());
    }
}
