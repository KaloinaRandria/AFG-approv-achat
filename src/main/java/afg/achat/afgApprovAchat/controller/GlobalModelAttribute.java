package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.service.parametre.ParametreApplicationService;
import afg.achat.afgApprovAchat.service.util.DeviseService;
import lombok.RequiredArgsConstructor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
@RequiredArgsConstructor
public class GlobalModelAttribute {

    private final DeviseService deviseService;
    private final ParametreApplicationService parametreService;

    @ModelAttribute
    public void addCurrentUri(HttpServletRequest request, Model model) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String cleanUri = uri.substring(contextPath.length());
//        System.out.println("=== Context PATH: " + contextPath);
//        System.out.println("=== Current URI: " + cleanUri);

        model.addAttribute("currentUri", cleanUri);

        // Pied de page des documents imprimés (fragment/pied-de-page) :
        // paramétré par l'ADMIN (écran Paramètres des documents), gardé en mémoire par le service
        model.addAttribute("piedDePage", parametreService.piedDePage());

        // Type de demande affiché : le menu distingue les demandes de fourniture des autres
        String typeDemande = request.getParameter("typeDemande");
        model.addAttribute("menuTypeDemande", typeDemande == null ? "" : typeDemande.trim().toUpperCase());

        // Pastille du menu : cours proposés qui attendent la Finance
        if (request.isUserInRole("ROLE_FINANCE") || request.isUserInRole("ROLE_ADMIN")) {
            model.addAttribute("menuCoursAValider", deviseService.compterPropositions());
        }
    }
}