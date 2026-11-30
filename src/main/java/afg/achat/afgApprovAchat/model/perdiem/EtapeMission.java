package afg.achat.afgApprovAchat.model.perdiem;

/**
 * Étapes du circuit d'une mission (ordre de mission et per diem) : description unique du circuit,
 * sur le modèle de {@link afg.achat.afgApprovAchat.model.util.EtapeWorkflow} pour les demandes d'achat.
 *
 * <p>Circuit (docs/plan-per-diem.md §4) : le collaborateur ne saisit rien.
 * BROUILLON (saisie du RH MAKER) → VALIDATION_DRH (RH CHECKER) → VALIDATION_CG (contrôleur de
 * gestion) → VALIDATION_SG → EMISE → PAYEE → CLOTUREE ; REFUSEE à une étape de validation ;
 * un renvoi du DRH ramène la mission en BROUILLON.</p>
 *
 * <p>Les noms des constantes sont enregistrés en base : ne pas les renommer.</p>
 */
public enum EtapeMission {

    //              libellé                             badge (Bootstrap)       icône                 valideur                 rôle requis
    BROUILLON      ("Brouillon (RH)",                   "bg-secondary",         "fa-pencil-alt",      null,                    null),
    VALIDATION_DRH ("En attente DRH",                   "bg-primary",           "fa-user-check",      "DRH",                   "RH+CHECKER"),
    VALIDATION_CG  ("En attente Contrôle de gestion",   "bg-info text-dark",    "fa-coins",           "Contrôleur de gestion", "CONTROLEUR"),
    VALIDATION_SG  ("En attente S.G.",                  "bg-warning text-dark", "fa-stamp",           "S.G.",                  "SG"),
    EMISE          ("Ordre de mission émis",            "bg-success",           "fa-check-circle",    null,                    null),
    PAYEE          ("Per diem payé",                    "bg-success",           "fa-money-bill-wave", null,                    null),
    CLOTUREE       ("Clôturée",                         "bg-dark",              "fa-archive",         null,                    null),
    REFUSEE        ("Refusée",                          "bg-danger",            "fa-times-circle",    null,                    null),
    ANNULEE        ("Annulée",                          "bg-danger",            "fa-ban",             null,                    null);

    private final String libelle;
    private final String badge;
    private final String icone;
    private final String valideur;
    private final String roleRequis;

    EtapeMission(String libelle, String badge, String icone, String valideur, String roleRequis) {
        this.libelle = libelle;
        this.badge = badge;
        this.icone = icone;
        this.valideur = valideur;
        this.roleRequis = roleRequis;
    }

    public String getLibelle() { return libelle; }

    public String getBadge() { return badge; }

    public String getIcone() { return icone; }

    /** Qui décide à cette étape (libellé), {@code null} hors validation. */
    public String getValideur() { return valideur; }

    /** Rôle (éventuellement composé, cf. Habilitations.aRole) de qui décide à cette étape. */
    public String getRoleRequis() { return roleRequis; }

    /** Étape où une décision (approuver, refuser) est attendue. */
    public boolean estUneValidation() {
        return roleRequis != null;
    }

    /** Étape suivante après approbation ; {@code null} hors validation. */
    public EtapeMission suivante() {
        return switch (this) {
            case VALIDATION_DRH -> VALIDATION_CG;
            case VALIDATION_CG -> VALIDATION_SG;
            case VALIDATION_SG -> EMISE;
            default -> null;
        };
    }

    /** Mission abandonnée : elle n'occupe plus la période du missionnaire (contrôle de chevauchement). */
    public boolean estAbandonnee() {
        return this == REFUSEE || this == ANNULEE;
    }
}
