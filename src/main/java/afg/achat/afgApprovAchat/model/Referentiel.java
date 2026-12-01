package afg.achat.afgApprovAchat.model;

/**
 * Schéma PostgreSQL du référentiel commun aux applis achat et process : utilisateurs, postes,
 * directions ({@code service}), photos, valideurs et demandes de compte.
 *
 * <p>Depuis la phase 4 du plan afg-rh ({@code afg-rh/docs/plan-centralisation-referentiel.md}),
 * les utilisateurs, postes et directions sont créés et modifiés dans l'appli <b>afg-rh</b> : l'appli
 * achat les lit seulement. Elle garde la main sur les rôles ({@code public.utilisateur_role}), les
 * valideurs ({@code utilisateur_validateur}), les demandes de compte (rôles) et le rattachement
 * d'un poste à une direction.
 */
public final class Referentiel {

    public static final String SCHEMA = "referentiel";

    /** Message affiché quand une action porte sur une donnée gérée dans afg-rh. */
    public static final String GERE_DANS_RH =
            "Les comptes, leurs informations (nom, email, poste, direction, supérieur, statut), les postes "
            + "et les directions se gèrent dans l'application RH (afg-rh). Ici, seuls les rôles et les "
            + "validateurs se modifient.";

    /** @throws IllegalArgumentException toujours : donnée gérée dans afg-rh */
    public static void refuserEcriture() {
        throw new IllegalArgumentException(GERE_DANS_RH);
    }

    private Referentiel() {
    }
}
