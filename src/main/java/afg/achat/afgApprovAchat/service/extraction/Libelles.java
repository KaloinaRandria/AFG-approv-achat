package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;

import java.util.function.Function;

/** Valeurs en clair pour les fichiers extraits. */
final class Libelles {

    private Libelles() {
    }

    /** {@code f(objet)}, ou {@code null} si l'objet est absent. */
    static <A, B> B si(A objet, Function<A, B> f) {
        return objet == null ? null : f.apply(objet);
    }

    static String nom(Utilisateur u) {
        if (u == null) return null;
        return ((u.getNom() == null ? "" : u.getNom()) + " " + (u.getPrenom() == null ? "" : u.getPrenom())).trim();
    }

    static String direction(Utilisateur u) {
        return u == null ? null : si(u.getService(), s -> s.getLibelle());
    }

    static String centre(CentreBudgetaire c) {
        return c == null ? null : c.getCodeCentre() + (c.getDescription() == null ? "" : " — " + c.getDescription());
    }

    static String statut(DemandeMere d) {
        return StatutDemande.getLibelle(d.getStatut());
    }

    static String transmission(DemandeMere.StatutTransmissionFinance s) {
        return s == null ? null : switch (s) {
            case NON_CONCERNEE -> "Non concernée";
            case A_TRANSMETTRE -> "À transmettre";
            case TRANSMISE_FINANCE -> "Transmise à la finance";
            case PAYEE -> "Payée";
            case ANNULEE -> "Annulée";
        };
    }

    static String statut(BonCommandeMere.StatutBonCommande s) {
        return s == null ? null : switch (s) {
            case BROUILLON -> "Brouillon";
            case EN_ATTENTE_VALIDATION -> "En attente de validation";
            case VALIDE -> "Validé";
            case ANNULE -> "Annulé";
        };
    }

    static String statut(BonSortieMere.StatutBonSortie s) {
        return s == null ? null : switch (s) {
            case BROUILLON -> "Brouillon";
            case CONFIRME -> "Confirmé";
            case ANNULE -> "Annulé";
        };
    }

    /** Quantité lue en texte dans une vue : nombre si possible. */
    static Object nombre(String texte) {
        if (texte == null || texte.isBlank()) return null;
        try {
            return Double.valueOf(texte.trim());
        } catch (NumberFormatException e) {
            return texte;
        }
    }
}
