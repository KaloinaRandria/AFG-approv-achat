package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etape;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat;

import java.util.ArrayList;
import java.util.List;

/**
 * Frise du circuit d'une mission, affichée sur la fiche avec le rendu commun des circuits
 * ({@link FriseCircuit}, fragment {@code fragment/circuit :: frise}) :
 *
 * <pre>
 * Saisie RH ─ DRH ─ Contrôle de gestion ─ S.G. ─ Avance (Finance) ─ Décompte de retour ─ Clôture
 * </pre>
 *
 * <p>Chaque étape est faite, en cours, à venir, refusée ou annulée ; une étape faite porte l'acteur et
 * la date de la dernière décision correspondante de l'historique, une étape refusée ou annulée ceux
 * de la décision qui a arrêté la mission.</p>
 */
public final class FriseMission {

    private static final String[][] ETAPES = {
            // libellé                      qui                       icône
            {"Saisie",                      "RH MAKER",               "fa-pencil-alt"},
            {"Validation DRH",              "RH CHECKER",             "fa-user-check"},
            {"Contrôle de gestion",         "Contrôleur de gestion",  "fa-coins"},
            {"Validation S.G.",             "Émission de l'OM",       "fa-stamp"},
            {"Avance",                      "Finance",                "fa-money-bill-wave"},
            {"Décompte de retour",          "RH, DRH, Finance",       "fa-balance-scale"},
            {"Clôture",                     "",                       "fa-archive"},
    };

    private FriseMission() {
    }

    /** Index de l'étape en cours (0 à 6) ; 7 quand tout est fait (mission clôturée). */
    static int indexEnCours(EtapeMission statut) {
        return switch (statut) {
            case BROUILLON -> 0;
            case VALIDATION_DRH -> 1;
            case VALIDATION_CG -> 2;
            case VALIDATION_SG -> 3;
            case EMISE -> 4;
            case PAYEE, REGULARISATION_DRH, SOLDE_A_REGLER -> 5;
            case CLOTUREE -> 7;
            case REFUSEE, ANNULEE -> -1;
        };
    }

    /** Étape de la frise à laquelle se rattache une décision de l'historique ; -1 si aucune. */
    static int indexDe(ValidationMission v) {
        return switch (v.getDecision()) {
            case SOUMISSION -> 0;
            case APPROBATION, REFUS -> switch (v.getEtape()) {
                case VALIDATION_DRH -> 1;
                case VALIDATION_CG -> 2;
                case VALIDATION_SG -> 3;
                case REGULARISATION_DRH -> 5;
                default -> -1;
            };
            case PAIEMENT -> v.getEtape() == EtapeMission.EMISE ? 4 : 6;
            case REGULARISATION -> 5;
            case RENVOI, ANNULATION -> -1;
        };
    }

    public static List<Etape> construire(Mission m, List<ValidationMission> historique) {
        int enCours = indexEnCours(m.getStatut());
        // Mission refusée ou annulée : où le circuit s'est arrêté
        int arret = -1;
        Etat etatArret = null;
        ValidationMission decisionArret = null;
        if (m.getStatut() == EtapeMission.REFUSEE || m.getStatut() == EtapeMission.ANNULEE) {
            etatArret = m.getStatut() == EtapeMission.REFUSEE ? Etat.REFUSE : Etat.ANNULEE_ICI;
            for (ValidationMission v : historique) {
                if (v.getDecision() == Decision.REFUS) {
                    arret = indexDe(v);
                    decisionArret = v;
                }
                if (v.getDecision() == Decision.ANNULATION) {
                    arret = v.getEtape() == EtapeMission.EMISE ? 4 : 5;
                    decisionArret = v;
                }
            }
            if (arret < 0) arret = 0;
        }

        // Dernière décision de chaque étape (acteur, date)
        ValidationMission[] derniere = new ValidationMission[ETAPES.length];
        for (ValidationMission v : historique) {
            int i = indexDe(v);
            if (i >= 0 && v.getDecision() != Decision.REFUS) derniere[i] = v;
        }
        // Décompte conforme : la clôture date du décompte
        if (m.getStatut() == EtapeMission.CLOTUREE && derniere[6] == null) derniere[6] = derniere[5];

        List<Etape> frise = new ArrayList<>();
        for (int i = 0; i < ETAPES.length; i++) {
            Etat etat;
            if (arret >= 0) {
                etat = i < arret ? Etat.FAIT : (i == arret ? etatArret : Etat.ABANDONNE);
            } else {
                etat = FriseCircuit.etatSelonPosition(i, enCours);
            }
            ValidationMission v = etat == Etat.FAIT ? derniere[i] : (i == arret ? decisionArret : null);
            // Mission du S.G. : l'étape S.G. est tenue par le D.G.
            String libelle = i == 3 && m.missionnaireEstSG() ? "Validation D.G." : ETAPES[i][0];
            frise.add(new Etape(libelle, ETAPES[i][1], ETAPES[i][2], etat,
                    v != null ? v.getActeur() : null, v != null ? v.getDateDecision() : null,
                    v != null ? v.getTitulaire() : null));
        }
        return frise;
    }
}
