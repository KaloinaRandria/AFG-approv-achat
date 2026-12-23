package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.parametre.ParametreApplication;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.parametre.ParametreApplicationService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Administration : paramètres des documents imprimés (pied de page). */
@Controller
@RequestMapping("/admin/parametres")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class ParametreApplicationController {

    private final ParametreApplicationService service;

    @PreAuthorize("hasAnyRole('ADMIN','AUDIT')")
    @GetMapping
    public String afficher(Model model) {
        ParametreApplication p = service.parametrePiedDePage().orElse(null);
        if (!model.containsAttribute("piedDePageSaisi")) {
            model.addAttribute("piedDePageSaisi", String.join("\n", service.piedDePage()));
        }
        model.addAttribute("parametre", p);
        model.addAttribute("lignesMax", ParametreApplicationService.LIGNES_MAX);
        model.addAttribute("longueurLigneMax", ParametreApplicationService.LONGUEUR_LIGNE_MAX);
        return "parametre/parametres-documents";
    }

    @PostMapping("/pied-de-page")
    public String enregistrerPiedDePage(@RequestParam("piedDePage") String piedDePage,
                                        @AuthenticationPrincipal Utilisateur admin,
                                        RedirectAttributes ra) {
        try {
            service.enregistrerPiedDePage(piedDePage, admin);
            ra.addFlashAttribute("ok", "Le pied de page des documents a été enregistré.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("ko", e.getMessage());
            ra.addFlashAttribute("piedDePageSaisi", piedDePage); // la saisie n'est pas perdue
        }
        return "redirect:/admin/parametres";
    }
}
