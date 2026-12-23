package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;

import java.time.LocalDateTime;

/**
 * Frise d'un circuit de validation, commune aux fiches demande, bon de commande et mission :
 * rendue par le fragment {@code fragment/circuit :: frise(etapes)} (style {@code .ui-steps} de commun.css,
 * repris de la fiche du bon de commande).
 *
 * <p>Chaque circuit construit sa liste d'{@link Etape} : {@code FriseDemande}, {@code FriseBonCommande},
 * {@code FriseMission}.</p>
 */
public final class FriseCircuit {

    /** État d'une étape ; {@code classe} : classe CSS ajoutée à {@code .ui-step}. */
    public enum Etat {
        FAIT("done", null),
        EN_COURS("current", null),
        A_VENIR("", null),
        /** Étape où le document a été refusé. */
        REFUSE("refused", "fa-times"),
        /** Étape où le document a été annulé. */
        ANNULEE_ICI("refused", "fa-ban"),
        /** Étape jamais atteinte d'un document refusé ou annulé. */
        ABANDONNE("abandoned", null);

        private final String classe;
        private final String icone;

        Etat(String classe, String icone) {
            this.classe = classe;
            this.icone = icone;
        }

        /** Classe CSS de l'étape dans {@code .ui-steps}. */
        public String getClasse() { return classe; }

        /** Icône qui remplace celle de l'étape ({@code null} : icône de l'étape). */
        public String getIcone() { return icone; }
    }

    /**
     * Une étape de la frise.
     *
     * @param libelle libellé court de l'étape (Moyens Généraux, S.G.…)
     * @param qui     qui doit agir, affiché tant que l'étape n'est pas faite
     * @param icone   icône Font Awesome de l'étape
     * @param acteur  auteur de la décision de l'étape (faite, refusée ou annulée), sinon {@code null}
     * @param date    date de cette décision, sinon {@code null}
     * @param titulaire personne remplacée par l'acteur (intérim), sinon {@code null}
     */
    public record Etape(String libelle, String qui, String icone, Etat etat, Utilisateur acteur, LocalDateTime date,
                        Utilisateur titulaire) {

        public Etape(String libelle, String qui, String icone, Etat etat, Utilisateur acteur, LocalDateTime date) {
            this(libelle, qui, icone, etat, acteur, date, null);
        }

        public static Etape faite(String libelle, String icone, Utilisateur acteur, LocalDateTime date) {
            return new Etape(libelle, null, icone, Etat.FAIT, acteur, date);
        }

        public boolean estFaite() { return etat == Etat.FAIT; }

        /** L'étape attend encore quelqu'un (en cours ou à venir). */
        public boolean estEnAttente() { return etat == Etat.EN_COURS || etat == Etat.A_VENIR; }

        /** Icône affichée : celle de l'état (refus, annulation) ou celle de l'étape. */
        public String iconeAffichee() { return etat.getIcone() != null ? etat.getIcone() : icone; }
    }

    private FriseCircuit() {
    }

    /** État d'une étape d'index {@code i} quand l'étape {@code enCours} attend une action. */
    public static Etat etatSelonPosition(int i, int enCours) {
        if (i < enCours) return Etat.FAIT;
        return i == enCours ? Etat.EN_COURS : Etat.A_VENIR;
    }
}
