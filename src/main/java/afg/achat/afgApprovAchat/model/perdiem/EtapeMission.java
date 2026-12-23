package afg.achat.afgApprovAchat.model.perdiem;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Étapes du circuit d'une mission (ordre de mission et per diem) : description unique du circuit,
 * sur le modèle de {@link afg.achat.afgApprovAchat.model.util.EtapeWorkflow} pour les demandes d'achat.
 *
 * <p>Circuit (docs/plan-per-diem.md §4, docs/plan-per-diem-lot5.md) : le collaborateur ne saisit rien.</p>
 * <pre>
 * BROUILLON (RH MAKER) → VALIDATION_DRH → VALIDATION_CG → VALIDATION_SG → EMISE (Finance : avance)
 *   → PAYEE (RH MAKER : décompte de retour) → CLOTUREE si conforme,
 *     sinon REGULARISATION_DRH (DRH) → SOLDE_A_REGLER (Finance : complément ou reversement) → CLOTUREE
 * REFUSEE à une étape de validation ; ANNULEE à EMISE ou PAYEE ; renvoi du DRH → BROUILLON ou PAYEE.
 * </pre>
 *
 * <p>Mission du S.G. : à l'étape VALIDATION_SG, c'est le D.G. (rôle {@link #ROLE_DG}) qui valide et
 * émet l'ordre de mission ({@link #roleRequisPour}, {@link Mission#roleRequis()}).</p>
 *
 * <p>Les noms des constantes sont enregistrés en base : ne pas les renommer.</p>
 */
public enum EtapeMission {

    //                  libellé                             badge (Bootstrap)       acteur                   rôle requis    action attendue
    BROUILLON          ("Brouillon (RH)",                   "bg-secondary",         null,                    null,          null),
    VALIDATION_DRH     ("En attente DRH",                   "bg-primary",           "DRH",                   "RH+CHECKER",  "Mission à valider"),
    VALIDATION_CG      ("En attente Contrôle de gestion",   "bg-info text-dark",    "Contrôleur de gestion", "CONTROLEUR",  "Mission à valider"),
    VALIDATION_SG      ("En attente S.G.",                  "bg-warning text-dark", "S.G.",                  "SG",          "Mission à valider"),
    EMISE              ("OM émis — avance à payer",         "bg-success",           "Finance",               "FINANCE",     "Avance du per diem à payer"),
    PAYEE              ("Avance payée",                     "bg-success",           "RH",                    "RH+MAKER",    "Décompte de retour à saisir"),
    REGULARISATION_DRH ("Décompte en attente DRH",          "bg-primary",           "DRH",                   "RH+CHECKER",  "Décompte de retour à valider"),
    SOLDE_A_REGLER     ("Solde à régler (Finance)",         "bg-warning text-dark", "Finance",               "FINANCE",     "Solde du per diem à régler"),
    CLOTUREE           ("Clôturée",                         "bg-dark",              null,                    null,          null),
    REFUSEE            ("Refusée",                          "bg-danger",            null,                    null,          null),
    ANNULEE            ("Annulée",                          "bg-danger",            null,                    null,          null);

    /** Rôle du D.G. : valide à la place du S.G. les missions dont le S.G. est le missionnaire. */
    public static final String ROLE_DG = "DG";
    public static final String VALIDEUR_DG = "D.G.";

    /** Étapes de validation de l'ordre de mission (approuver, refuser) : MissionWorkflowService. */
    private static final Set<EtapeMission> VALIDATIONS = EnumSet.of(VALIDATION_DRH, VALIDATION_CG, VALIDATION_SG);

    private final String libelle;
    private final String badge;
    private final String valideur;
    private final String roleRequis;
    private final String actionAttendue;

    EtapeMission(String libelle, String badge, String valideur, String roleRequis, String actionAttendue) {
        this.libelle = libelle;
        this.badge = badge;
        this.valideur = valideur;
        this.roleRequis = roleRequis;
        this.actionAttendue = actionAttendue;
    }

    public String getLibelle() { return libelle; }

    public String getBadge() { return badge; }

    /** Qui agit à cette étape (libellé), {@code null} si la mission n'attend personne. */
    public String getValideur() { return valideur; }

    /** Rôle (éventuellement composé, cf. Habilitations.aRole) de qui agit à cette étape. */
    public String getRoleRequis() { return roleRequis; }

    /**
     * Rôle de qui agit à cette étape pour une mission donnée : le D.G. remplace le S.G. quand le
     * missionnaire est le S.G. (il ne peut pas valider sa propre mission).
     */
    public String roleRequisPour(boolean missionnaireEstSG) {
        return this == VALIDATION_SG && missionnaireEstSG ? ROLE_DG : roleRequis;
    }

    /** Qui agit à cette étape pour une mission donnée (libellé) : D.G. pour une mission du S.G. */
    public String valideurPour(boolean missionnaireEstSG) {
        return this == VALIDATION_SG && missionnaireEstSG ? VALIDEUR_DG : valideur;
    }

    /** Rôles qui peuvent agir à cette étape, selon la mission (S.G. ou D.G. à VALIDATION_SG). */
    public List<String> rolesPossibles() {
        if (roleRequis == null) return List.of();
        return this == VALIDATION_SG ? List.of(roleRequis, ROLE_DG) : List.of(roleRequis);
    }

    /** Action attendue à cette étape (listes « à traiter », mails). */
    public String getActionAttendue() { return actionAttendue; }

    /** Étape de validation de l'ordre de mission (DRH, contrôle de gestion, S.G.). */
    public boolean estUneValidation() {
        return VALIDATIONS.contains(this);
    }

    /** Décision qu'un intérimaire peut prendre : les validations et le décompte de retour, jamais un paiement ni une saisie. */
    public boolean seTransmetParInterim() {
        return estUneValidation() || this == REGULARISATION_DRH;
    }

    /** La mission attend l'action de quelqu'un (validation, paiement, décompte). */
    public boolean attendUneAction() {
        return roleRequis != null;
    }

    /** Étape suivante après approbation d'une validation ; {@code null} sinon. */
    public EtapeMission suivante() {
        return switch (this) {
            case VALIDATION_DRH -> VALIDATION_CG;
            case VALIDATION_CG -> VALIDATION_SG;
            case VALIDATION_SG -> EMISE;
            default -> null;
        };
    }

    /** L'ordre de mission a été émis (numéroté) et reste valable. */
    public boolean estApresEmission() {
        return this == EMISE || this == PAYEE || this == REGULARISATION_DRH || this == SOLDE_A_REGLER || this == CLOTUREE;
    }

    /** Mission abandonnée : elle n'occupe plus la période du missionnaire (contrôle de chevauchement). */
    public boolean estAbandonnee() {
        return this == REFUSEE || this == ANNULEE;
    }
}
