package afg.achat.afgApprovAchat.model.perdiem;

import java.util.EnumSet;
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
 * <p>Les noms des constantes sont enregistrés en base : ne pas les renommer.</p>
 */
public enum EtapeMission {

    //                  libellé                             badge (Bootstrap)       icône                  acteur                   rôle requis    action attendue
    BROUILLON          ("Brouillon (RH)",                   "bg-secondary",         "fa-pencil-alt",       null,                    null,          null),
    VALIDATION_DRH     ("En attente DRH",                   "bg-primary",           "fa-user-check",       "DRH",                   "RH+CHECKER",  "Mission à valider"),
    VALIDATION_CG      ("En attente Contrôle de gestion",   "bg-info text-dark",    "fa-coins",            "Contrôleur de gestion", "CONTROLEUR",  "Mission à valider"),
    VALIDATION_SG      ("En attente S.G.",                  "bg-warning text-dark", "fa-stamp",            "S.G.",                  "SG",          "Mission à valider"),
    EMISE              ("OM émis — avance à payer",         "bg-success",           "fa-check-circle",     "Finance",               "FINANCE",     "Avance du per diem à payer"),
    PAYEE              ("Avance payée",                     "bg-success",           "fa-money-bill-wave",  "RH",                    "RH+MAKER",    "Décompte de retour à saisir"),
    REGULARISATION_DRH ("Décompte en attente DRH",          "bg-primary",           "fa-balance-scale",    "DRH",                   "RH+CHECKER",  "Décompte de retour à valider"),
    SOLDE_A_REGLER     ("Solde à régler (Finance)",         "bg-warning text-dark", "fa-hand-holding-usd", "Finance",               "FINANCE",     "Solde du per diem à régler"),
    CLOTUREE           ("Clôturée",                         "bg-dark",              "fa-archive",          null,                    null,          null),
    REFUSEE            ("Refusée",                          "bg-danger",            "fa-times-circle",     null,                    null,          null),
    ANNULEE            ("Annulée",                          "bg-danger",            "fa-ban",              null,                    null,          null);

    /** Étapes de validation de l'ordre de mission (approuver, refuser) : MissionWorkflowService. */
    private static final Set<EtapeMission> VALIDATIONS = EnumSet.of(VALIDATION_DRH, VALIDATION_CG, VALIDATION_SG);

    private final String libelle;
    private final String badge;
    private final String icone;
    private final String valideur;
    private final String roleRequis;
    private final String actionAttendue;

    EtapeMission(String libelle, String badge, String icone, String valideur, String roleRequis, String actionAttendue) {
        this.libelle = libelle;
        this.badge = badge;
        this.icone = icone;
        this.valideur = valideur;
        this.roleRequis = roleRequis;
        this.actionAttendue = actionAttendue;
    }

    public String getLibelle() { return libelle; }

    public String getBadge() { return badge; }

    public String getIcone() { return icone; }

    /** Qui agit à cette étape (libellé), {@code null} si la mission n'attend personne. */
    public String getValideur() { return valideur; }

    /** Rôle (éventuellement composé, cf. Habilitations.aRole) de qui agit à cette étape. */
    public String getRoleRequis() { return roleRequis; }

    /** Action attendue à cette étape (listes « à traiter », mails). */
    public String getActionAttendue() { return actionAttendue; }

    /** Étape de validation de l'ordre de mission (DRH, contrôle de gestion, S.G.). */
    public boolean estUneValidation() {
        return VALIDATIONS.contains(this);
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
