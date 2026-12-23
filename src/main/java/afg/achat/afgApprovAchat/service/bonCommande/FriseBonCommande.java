package afg.achat.afgApprovAchat.service.bonCommande;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.EtapeValidation;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.StatutBonCommande;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etape;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat;

import java.util.List;

/**
 * Frise du circuit d'un bon de commande manuel ({@link FriseCircuit}) :
 * Création ─ Soumission ─ Moyens Généraux ─ S.G.
 *
 * <p>Un bon rejeté revient en brouillon : la soumission redevient l'étape en cours (le motif du rejet
 * est affiché sous la frise). Un bon annulé l'est depuis le brouillon, à l'étape de soumission.</p>
 */
public final class FriseBonCommande {

    private FriseBonCommande() {
    }

    public static List<Etape> construire(BonCommandeMere bc) {
        StatutBonCommande statut = bc.getStatut();
        int enCours;
        if (statut == StatutBonCommande.VALIDE) {
            enCours = 4;
        } else if (statut == StatutBonCommande.EN_ATTENTE_VALIDATION) {
            enCours = bc.getEtapeValidation() == EtapeValidation.SG ? 3 : 2;
        } else {
            enCours = 1;   // brouillon (éventuellement après un rejet) ou annulé avant soumission
        }
        boolean annule = statut == StatutBonCommande.ANNULE;

        return List.of(
                Etape.faite("Création", "fa-pen", bc.getCreateur(), bc.getDateCreation()),
                etape("Soumission", "Créateur", "fa-paper-plane",
                        annule ? Etat.ANNULEE_ICI : FriseCircuit.etatSelonPosition(1, enCours), bc, 1),
                etape("Moyens Généraux", "Moyens Généraux", "fa-clipboard-check",
                        annule ? Etat.ABANDONNE : FriseCircuit.etatSelonPosition(2, enCours), bc, 2),
                etape("S.G.", "S.G.", "fa-stamp",
                        annule ? Etat.ABANDONNE : FriseCircuit.etatSelonPosition(3, enCours), bc, 3));
    }

    private static Etape etape(String libelle, String qui, String icone, Etat etat, BonCommandeMere bc, int i) {
        if (etat != Etat.FAIT) return new Etape(libelle, qui, icone, etat, null, null);
        return switch (i) {
            case 1 -> new Etape(libelle, qui, icone, etat,
                    bc.getSoumisPar() != null ? bc.getSoumisPar() : bc.getCreateur(), bc.getDateSoumission());
            case 2 -> new Etape(libelle, qui, icone, etat, bc.getValideMgPar(), bc.getDateValidationMg(),
                    bc.getValideMgPour());
            default -> new Etape(libelle, qui, icone, etat, bc.getValideSgPar(), bc.getDateValidationSg(),
                    bc.getValideSgPour());
        };
    }
}
