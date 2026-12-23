package afg.achat.afgApprovAchat.service.interim;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.function.Supplier;

/**
 * En quelle qualité une personne décide d'un bon de commande, d'une mission ou d'un inventaire : en son
 * nom, par intérim, ou pas du tout. Mêmes règles que pour les demandes d'achat
 * ({@code WorkflowService.calculerDroits}, {@code docs/plan-interim.md} § 4).
 *
 * @param enSonNom   elle a elle-même le droit de décider
 * @param titulaires sinon, personnes au nom de qui elle peut décider
 * @param dejaDecide elle aurait le droit de décider, mais elle a déjà pris une autre étape et l'une des
 *                   deux est tenue par intérim
 */
public record DroitDecision(boolean enSonNom, List<Utilisateur> titulaires, boolean dejaDecide) {

    public static final DroitDecision AUCUN = new DroitDecision(false, List.of(), false);
    private static final DroitDecision DEJA_DECIDE = new DroitDecision(false, List.of(), true);

    public static final String MESSAGE_DEJA_DECIDE = "Vous avez déjà décidé d'une autre étape de ce dossier, et "
            + "l'une des deux l'est par intérim : une autre personne doit prendre cette décision.";

    /**
     * Décision déjà prise à une étape tenue par un autre rôle.
     *
     * @param titulaire personne remplacée ; {@code null} si l'acteur a décidé en son nom
     */
    public record DecisionPassee(Utilisateur acteur, Utilisateur titulaire) {}

    /**
     * Le droit propre passe avant l'intérim. Un rôle composé doit être porté en entier par le titulaire,
     * et ni lui ni l'intérimaire ne peut être auteur du dossier. L'audit ne décide jamais.
     *
     * @param role         rôle de l'étape en cours
     * @param droitPropre  la personne a le rôle et respecte les quatre yeux
     * @param remplaces    personnes qu'elle remplace aujourd'hui
     * @param autresEtapes décisions déjà prises aux étapes d'un autre rôle
     */
    public static DroitDecision calculer(Utilisateur u, Authentication auth, String role, boolean droitPropre,
                                         Supplier<List<Utilisateur>> remplaces,
                                         Supplier<List<DecisionPassee>> autresEtapes, Utilisateur... auteurs) {
        if (droitPropre) {
            return !Habilitations.estAdmin(auth) && tientUneAutreEtape(u, true, autresEtapes.get())
                    ? DEJA_DECIDE : new DroitDecision(true, List.of(), false);
        }
        if (Habilitations.estAudit(auth)) return AUCUN;
        List<Utilisateur> titulaires = remplaces.get().stream()
                .filter(t -> Habilitations.compteARole(t, role))
                .filter(t -> Habilitations.respecteQuatreYeuxParInterim(u, t, auteurs)).toList();
        if (titulaires.isEmpty()) return AUCUN;
        return tientUneAutreEtape(u, false, autresEtapes.get())
                ? DEJA_DECIDE : new DroitDecision(false, titulaires, false);
    }

    /**
     * Une même personne ne tient pas deux étapes si l'une l'est par intérim.
     *
     * @param enSonNom elle déciderait en son nom : seules ses décisions prises par intérim la bloquent
     */
    public static boolean tientUneAutreEtape(Utilisateur u, boolean enSonNom, List<DecisionPassee> autresEtapes) {
        return autresEtapes.stream().anyMatch(d -> Habilitations.estLaMemePersonne(d.acteur(), u)
                && (!enSonNom || d.titulaire() != null));
    }

    /**
     * Mails « à valider » : retire les personnes que {@link #tientUneAutreEtape} empêche de décider. Un
     * administrateur prévenu en son nom le reste.
     */
    public static List<InterimService.Destinataire> sansDejaDecide(List<InterimService.Destinataire> destinataires,
                                                                   List<DecisionPassee> autresEtapes) {
        return destinataires.stream().filter(d -> {
            boolean enSonNom = d.titulaire() == null;
            return enSonNom && Habilitations.compteARole(d.personne(), Habilitations.ADMIN)
                    || !tientUneAutreEtape(d.personne(), enSonNom, autresEtapes);
        }).toList();
    }

    public boolean autorise() {
        return enSonNom || parInterim();
    }

    public boolean parInterim() {
        return !titulaires.isEmpty();
    }

    /** Décision possible par intérim, au nom de cette personne ({@code null} : de n'importe laquelle). */
    public boolean parInterimDe(Utilisateur titulaire) {
        return titulaire == null ? parInterim()
                : Habilitations.estAuteur(titulaire, titulaires.toArray(Utilisateur[]::new));
    }

    /**
     * Personne à inscrire comme remplacée ; {@code null} si la décision est prise en son nom. L'intérimaire
     * doit l'avoir indiquée : il ne décide jamais pour quelqu'un sans l'avoir vu à l'écran.
     *
     * @throws IllegalArgumentException titulaire absent ou qui n'est pas remplacé
     */
    public Utilisateur titulaireChoisi(Integer titulaireId) {
        if (!parInterim()) return null;
        return titulaires.stream().filter(t -> titulaireId != null && t.getId() == titulaireId).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Vous décidez par intérim : indiquez au nom de "
                        + "qui, après avoir rechargé la fiche."));
    }
}
