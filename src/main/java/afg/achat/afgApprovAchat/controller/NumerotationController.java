package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.service.numerotation.NumerotationService;
import afg.achat.afgApprovAchat.service.numerotation.TypeNumerotation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Paramétrage du numéro de départ des bons de commande (Moyens Généraux) et des ordres de mission
 * (RH + MAKER). Le droit sur chaque document est dans {@link TypeNumerotation#peutParametrer}.
 */
@Controller
@RequestMapping("/numerotation")
@PreAuthorize("hasAnyRole('ADMIN','MOYENS_GENERAUX') or (hasRole('RH') and hasRole('MAKER'))")
@RequiredArgsConstructor
public class NumerotationController {

    private final NumerotationService numerotationService;

    @PreAuthorize("hasAnyRole('ADMIN','MOYENS_GENERAUX','AUDIT') or (hasRole('RH') and hasRole('MAKER'))")
    @GetMapping
    public String page(Model model, Authentication auth) {
        model.addAttribute("numerotations", numerotationService.etats(auth));
        return "numerotation/numerotation-saisie";
    }

    @PostMapping("/{type}")
    public String definir(@PathVariable TypeNumerotation type,
                          @RequestParam(name = "prochain", required = false) String prochain,
                          Authentication auth,
                          RedirectAttributes redirectAttributes) {
        try {
            String numero = numerotationService.definirProchain(type, lireEntier(prochain), auth);
            redirectAttributes.addFlashAttribute("ok", type.getLibelle() + " : le prochain numéro sera " + numero + ".");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("ko", e.getMessage());
        }
        return "redirect:/numerotation";
    }

    /** {@code null} si la saisie n'est pas un nombre entier : le service donne le message d'erreur. */
    private static Integer lireEntier(String saisie) {
        try {
            return saisie == null ? null : Integer.valueOf(saisie.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
