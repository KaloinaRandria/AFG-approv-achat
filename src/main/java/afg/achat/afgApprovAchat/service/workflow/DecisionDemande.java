package afg.achat.afgApprovAchat.service.workflow;

import org.springframework.web.multipart.MultipartFile;

/**
 * Données saisies avec une décision sur la fiche d'une demande.
 * Seuls certains champs servent selon l'étape (MG : nature OPEX/CAPEX, priorité,
 * mode de traitement ; contrôleur : ligne budgétaire et commentaire).
 *
 * @param etapeVue statut de la demande quand la fiche a été affichée : la décision est refusée si la
 *                 demande a changé d'étape depuis ; {@code null} = pas de contrôle
 * @param titulaireId personne au nom de qui l'intérimaire décide ; {@code null} = en son propre nom
 */
public record DecisionDemande(String commentaire,
                              MultipartFile[] piecesJointes,
                              String natureDemande,
                              String priorite,
                              String modeTraitement,
                              String ligneBudgetaire,
                              String commentaireControleur,
                              Integer etapeVue,
                              Integer titulaireId) {

    /** Décision prise en son propre nom. */
    public DecisionDemande(String commentaire, MultipartFile[] piecesJointes, String natureDemande, String priorite,
                           String modeTraitement, String ligneBudgetaire, String commentaireControleur, Integer etapeVue) {
        this(commentaire, piecesJointes, natureDemande, priorite, modeTraitement, ligneBudgetaire,
                commentaireControleur, etapeVue, null);
    }

    public String commentaireNettoye() {
        return commentaire == null ? "" : commentaire.trim();
    }
}
