package afg.achat.afgApprovAchat.service.workflow;

import org.springframework.web.multipart.MultipartFile;

/**
 * Données saisies avec une décision sur la fiche d'une demande.
 * Seuls certains champs servent selon l'étape (MG : nature OPEX/CAPEX, priorité,
 * mode de traitement ; contrôleur : ligne budgétaire et commentaire).
 *
 * @param etapeVue statut de la demande quand la fiche a été affichée : la décision est refusée si la
 *                 demande a changé d'étape depuis ; {@code null} = pas de contrôle
 */
public record DecisionDemande(String commentaire,
                              MultipartFile[] piecesJointes,
                              String natureDemande,
                              String priorite,
                              String modeTraitement,
                              String ligneBudgetaire,
                              String commentaireControleur,
                              Integer etapeVue) {

    public String commentaireNettoye() {
        return commentaire == null ? "" : commentaire.trim();
    }
}
