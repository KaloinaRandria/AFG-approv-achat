package afg.achat.afgApprovAchat.model.util;

import java.time.LocalDateTime;

/**
 * Document dont les montants sont exprimés dans une devise (demande, bon de commande).
 *
 * <p>La devise et son cours en ariary sont copiés sur le document quand la devise est choisie,
 * puis figés quand le document n'est plus modifiable : un ancien document garde ainsi le taux
 * de son époque, même si le cours de la devise change ensuite.</p>
 *
 * <p>Les documents antérieurs à la devise n'en ont pas : ils sont en ariary (taux 1).</p>
 *
 * <p>Tant que la Finance n'a pas validé de cours pour la devise, le taux est inconnu ({@code null}) :
 * le document n'a pas de contre-valeur en ariary. Voir {@code CoursOfficielService}.</p>
 *
 * <p>Ce taux est <strong>indicatif</strong> : il sert au circuit de validation et à la valorisation
 * du stock. Le taux réel d'un paiement direct est saisi par la Finance au moment du paiement et
 * enregistré sur le paiement ({@code PaiementDirect}), sans modifier le document.</p>
 */
public interface DocumentEnDevise {

    Devise getDevise();

    void setDevise(Devise devise);

    /** Cours de la devise en ariary au moment où elle a été choisie (1 pour l'ariary, null si inconnu). */
    Double getTauxChange();

    void setTauxChange(Double tauxChange);

    LocalDateTime getDateTaux();

    void setDateTaux(LocalDateTime dateTaux);

    /** Code ISO 4217 de la devise ; l'ariary si aucune n'est enregistrée. */
    default String getCodeDevise() {
        Devise d = getDevise();
        return d != null && d.getAcronyme() != null ? d.getAcronyme() : Devise.CODE_REFERENCE;
    }

    /** Le document est en ariary, ou sa devise a un taux : les conversions sont possibles. */
    default boolean isTauxConnu() {
        return !isDeviseEtrangere() || (getTauxChange() != null && getTauxChange() > 0);
    }

    /**
     * Taux utilisé pour les conversions (1 pour un document en ariary).
     *
     * @throws IllegalStateException si le taux est inconnu : vérifier {@link #isTauxConnu()} avant
     */
    default double getTauxEffectif() {
        if (!isTauxConnu()) {
            throw new IllegalStateException("Le taux " + getCodeDevise() + " reste à définir par la Finance.");
        }
        Double t = getTauxChange();
        return t == null || t <= 0 ? 1 : t;
    }

    /** Le document n'est pas en ariary. */
    default boolean isDeviseEtrangere() {
        return !Devise.CODE_REFERENCE.equalsIgnoreCase(getCodeDevise());
    }

    /** Contre-valeur en ariary d'un montant exprimé dans la devise du document. */
    default double enAriary(double montant) {
        return montant * getTauxEffectif();
    }

    /**
     * Contre-valeur en ariary à enregistrer (au centime), {@code null} si le montant
     * n'est pas renseigné ou si le taux est inconnu.
     * Calculée au cours figé du document : elle ne bouge plus quand le cours de la devise change.
     */
    default Double contreValeurAriary(Double montant) {
        return montant == null || !isTauxConnu() ? null : Math.round(enAriary(montant) * 100) / 100.0;
    }

    /** Montant en ariary exprimé dans la devise du document. */
    default double depuisAriary(double montantAriary) {
        return montantAriary / getTauxEffectif();
    }

    /** Choisit la devise et copie son cours officiel ({@code null} s'il n'y en a pas encore). Sans devise = ariary. */
    default void appliquerDevise(Devise devise, LocalDateTime maintenant) {
        setDevise(devise);
        setTauxChange(!isDeviseEtrangere() ? Double.valueOf(1) : devise.getCoursAriary() > 0 ? Double.valueOf(devise.getCoursAriary()) : null);
        setDateTaux(maintenant);
    }
}
