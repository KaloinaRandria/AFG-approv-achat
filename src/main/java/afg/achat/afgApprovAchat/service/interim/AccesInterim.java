package afg.achat.afgApprovAchat.service.interim;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonCommande.BonCommandeMereRepo;
import afg.achat.afgApprovAchat.repository.stock.inventaire.InventaireRepo;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeManuelService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.stock.InventaireService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Ouvre à l'intérimaire les seuls écrans de décision réservés par {@code @PreAuthorize} aux rôles du
 * titulaire : {@code or @accesInterim.bonsCommande(authentication)}. Le droit de décider est ensuite
 * contrôlé dans les services.
 */
@Component("accesInterim")
@RequiredArgsConstructor
public class AccesInterim {

    private final UtilisateurService utilisateurService;
    private final BonCommandeManuelService bonCommandeManuelService;
    private final BonCommandeMereRepo bonCommandeMereRepo;
    private final InventaireService inventaireService;
    private final InventaireRepo inventaireRepo;

    /** Remplace aujourd'hui un valideur de bons de commande. */
    public boolean bonsCommande(Authentication auth) {
        Utilisateur u = personne(auth);
        return u != null && !bonCommandeManuelService.etapesParInterim(u).isEmpty();
    }

    /** Bon qui attend une personne qu'il remplace, ou qu'il a décidé par intérim. */
    public boolean bonCommande(Authentication auth, String id) {
        Utilisateur u = personne(auth);
        return u != null && bonCommandeMereRepo.findById(id)
                .filter(bc -> bonCommandeManuelService.consulteParInterim(bc, u)).isPresent();
    }

    /** Remplace aujourd'hui un valideur d'inventaires. */
    public boolean inventaires(Authentication auth) {
        Utilisateur u = personne(auth);
        return u != null && inventaireService.remplaceUnValideur(u);
    }

    /** Inventaire qui attend une personne qu'il remplace, ou qu'il a décidé par intérim. */
    public boolean inventaire(Authentication auth, int id) {
        Utilisateur u = personne(auth);
        return u != null && inventaireRepo.findById(id)
                .filter(i -> inventaireService.consulteParInterim(i, u)).isPresent();
    }

    /** Compte connecté ; {@code null} pour l'audit, qui ne remplace personne. */
    private Utilisateur personne(Authentication auth) {
        return auth == null || Habilitations.estAudit(auth) || !(auth.getPrincipal() instanceof Utilisateur p)
                ? null : utilisateurService.getUtilisateurByMail(p.getMail());
    }
}
