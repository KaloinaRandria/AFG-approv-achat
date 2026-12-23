package afg.achat.afgApprovAchat.model.util;

public final class StatutDemande {

    // ----- Brouillon : enregistrée par le demandeur, modifiable, pas encore soumise -----
    // (les requêtes de statistiques l'écartent avec la valeur littérale 2)
    public static final int BROUILLON = 2;

    // ----- Etat initial : soumise, en attente du N+1 -----
    public static final int CREE = 1;

    // ----- Workflow normal -----
    public static final int VALIDATION_N1 = 11;   // Manager N+1
    public static final int VALIDATION_N2 = 12;   // Moyens Généraux (validation normale)
    public static final int VALIDATION_N3 = 13;   // Contrôleur de gestion
    public static final int VALIDATION_N4 = 14;   // DFC
    public static final int VALIDE = 15;          // Validation finale (SG)



    // ----- Workflow CODEP -----
    public static final int DECISION_CODEP = 20;  // En attente décision CODEP

    // ----- Etat final négatif -----
    public static final int REFUSE = -1;

    // ----- Demande validée puis abandonnée avant tout engagement (commande, sortie, paiement) -----
    // (les requêtes de statistiques l'écartent avec la valeur littérale -2)
    public static final int ANNULEE = -2;

    public static String getLibelle(int statut) {
        return switch (statut) {
            case BROUILLON     -> "Brouillon";
            case CREE          -> "Validation N+1";
            case VALIDATION_N1 -> "Validation Moyens Généraux";
            case VALIDATION_N2 -> "Validation Contrôleur";
            case VALIDATION_N3 -> "Validation DFC";
            case VALIDATION_N4 -> "Validation SG";
            case DECISION_CODEP -> "Décision CODEP";
            case VALIDE -> "Validée";
            case REFUSE        -> "Refusée";
            case ANNULEE       -> "Annulée";
            default            -> "Étape inconnue";
        };
    }
}

 