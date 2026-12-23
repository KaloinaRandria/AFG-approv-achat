package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;

import java.util.List;

/**
 * Droits de décision d'un utilisateur sur une demande, à son étape actuelle.
 * Source unique utilisée par la fiche (affichage des boutons) et par les actions (contrôle).
 *
 * @param estNPlus1            l'utilisateur est le supérieur hiérarchique direct du demandeur (ou le remplace)
 * @param estValidateurAssigne l'utilisateur est validateur assigné du demandeur (ou le remplace)
 * @param titulaires           personnes au nom de qui l'utilisateur peut décider ; vide = en son propre nom
 * @param dejaDecide           il aurait le droit de décider, mais il a déjà pris une autre étape et l'une
 *                             des deux est tenue par intérim
 */
public record DroitsDecision(boolean estNPlus1, boolean estValidateurAssigne,
                             boolean n1, boolean mg, boolean controleur,
                             boolean dfc, boolean sg, boolean codep,
                             List<Utilisateur> titulaires, boolean dejaDecide) {

    public boolean auMoinsUn() {
        return n1 || mg || controleur || dfc || sg || codep;
    }

    /** La décision serait prise au nom d'un titulaire absent. */
    public boolean parInterim() {
        return auMoinsUn() && !titulaires.isEmpty();
    }

    /** Titulaire à inscrire sur une modification (prix, quantité…) ; {@code null} = en son propre nom. */
    public Utilisateur titulaireParDefaut() {
        return parInterim() ? titulaires.get(0) : null;
    }
}
