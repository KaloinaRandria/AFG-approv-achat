package afg.achat.afgApprovAchat.service.securite;

import afg.achat.afgApprovAchat.model.utilisateur.Role;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import org.springframework.security.core.Authentication;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Habilitations « créateur / valideur », avec deux rôles génériques valables pour tous les domaines :
 * <ul>
 *   <li>{@link #MAKER} : saisit et soumet (bon de commande manuel, compte utilisateur…) ;</li>
 *   <li>{@link #CHECKER} : valide ou rejette ce qu'un autre a soumis.</li>
 * </ul>
 * Le domaine est donné par le rôle métier de l'utilisateur : {@link #MG} (MOYENS_GENERAUX : bons de
 * commande, CODEP, transmission finance) ou {@link #IT} (comptes utilisateurs). Un utilisateur
 * IT + CHECKER valide les comptes, un utilisateur MOYENS_GENERAUX + CHECKER valide les bons de commande.
 * Un nouveau domaine n'a besoin d'aucun rôle supplémentaire. L'administrateur a toujours les deux habilitations.
 *
 * <p>Un rôle requis peut être composé : {@code "MOYENS_GENERAUX+CHECKER"} exige les deux rôles
 * (voir {@link #aRole}).</p>
 *
 * <p>Le principe des quatre yeux (une autre personne que l'auteur valide) est défini une seule fois,
 * ici : {@link #peutValiderDemandeDe}, {@link #respecteQuatreYeux}, {@link #estAuteur}.</p>
 *
 * <p>Utilisable dans une annotation : {@code @PreAuthorize("T(afg.achat.afgApprovAchat.service.securite.Habilitations).peutCreer(authentication, 'IT')")}.</p>
 */
public final class Habilitations {

    /** Rôle générique : saisit et soumet. */
    public static final String MAKER = "MAKER";
    /** Rôle générique : valide ou rejette. */
    public static final String CHECKER = "CHECKER";

    /** Domaine Moyens Généraux (rôle métier). */
    public static final String MG = "MOYENS_GENERAUX";
    /**
     * Domaine Informatique (rôle métier) : gestion des utilisateurs, et sortie de stock du matériel
     * informatique ({@link DomaineSortie}).
     */
    public static final String IT = "IT";
    /**
     * Domaine Ressources humaines (rôle métier) : missions et per diem.
     * RH seul consulte ; RH + MAKER saisit (barème, montant des missions) ; RH + CHECKER (DRH) valide.
     */
    public static final String RH = "RH";

    public static final String ADMIN = "ADMIN";

    /**
     * Audit : consulte toute l'application (sauf la configuration des mails) et ne modifie rien.
     * Ne se cumule qu'avec {@link #USER} ({@link #verifierCumulAudit}). Ne jamais l'ajouter au
     * contrôle d'accès d'une écriture.
     */
    public static final String AUDIT = "AUDIT";

    /** Accès minimal : connexion et saisie de ses propres demandes. */
    public static final String USER = "USER";

    /** Séparateur d'un rôle composé : tous les rôles sont exigés. */
    public static final String ET = "+";

    private Habilitations() {}

    // ── Noms des rôles ───────────────────────────────────────────────────────

    /** Rôle composé du créateur d'un domaine : {@code IT+MAKER}. */
    public static String roleMaker(String domaine) {
        return domaine + ET + MAKER;
    }

    /** Rôle composé du valideur d'un domaine : {@code IT+CHECKER}. */
    public static String roleChecker(String domaine) {
        return domaine + ET + CHECKER;
    }

    /** Libellé lisible d'un rôle, éventuellement composé : {@code IT + CHECKER}. */
    public static String libelle(String role) {
        return role == null ? "" : role.replace(ET, " " + ET + " ");
    }

    // ── Contrôles ────────────────────────────────────────────────────────────

    /**
     * L'utilisateur connecté a le rôle (nom en base, sans le préfixe ROLE_). Un rôle composé
     * ({@code MOYENS_GENERAUX+CHECKER}) exige chacun de ses rôles.
     */
    public static boolean aRole(Authentication auth, String role) {
        if (auth == null || role == null || role.isBlank()) return false;
        for (String r : role.split("\\" + ET)) {
            String autorite = "ROLE_" + r.trim();
            if (auth.getAuthorities().stream().noneMatch(a -> autorite.equals(a.getAuthority()))) {
                return false;
            }
        }
        return true;
    }

    public static boolean estAdmin(Authentication auth) {
        return aRole(auth, ADMIN);
    }

    public static boolean estAudit(Authentication auth) {
        return aRole(auth, AUDIT);
    }

    /**
     * Saisir / soumettre dans le domaine : administrateur, rôle du domaine + {@link #MAKER},
     * ou l'un des rôles équivalents (ex. MOYENS_GENERAUX seul pour les bons de commande manuels).
     */
    public static boolean peutCreer(Authentication auth, String domaine, String... rolesEquivalents) {
        return estAdmin(auth) || aRole(auth, roleMaker(domaine)) || aUnDe(auth, rolesEquivalents);
    }

    /** Valider / rejeter dans le domaine : administrateur, rôle du domaine + {@link #CHECKER} ou rôle équivalent. */
    public static boolean peutValider(Authentication auth, String domaine, String... rolesEquivalents) {
        return estAdmin(auth) || aRole(auth, roleChecker(domaine)) || aUnDe(auth, rolesEquivalents);
    }

    // ── Principe des quatre yeux (maker / checker) ───────────────────────────
    // Règle unique de l'application : ce qu'une personne a saisi ou soumis se valide par une autre.
    // Les services décrivent seulement qui sont les auteurs de leur objet (créateur, soumetteur,
    // compteur…) ; la comparaison des personnes et l'exception de l'administrateur sont ici.

    /** Même compte (comparaison par identifiant) ; faux si l'un des deux est inconnu. */
    public static boolean estLaMemePersonne(Utilisateur a, Utilisateur b) {
        return a != null && b != null && a.getId() == b.getId();
    }

    /** La personne est l'un des auteurs indiqués. */
    public static boolean estAuteur(Utilisateur personne, Utilisateur... auteurs) {
        if (auteurs == null) return false;
        for (Utilisateur a : auteurs) {
            if (estLaMemePersonne(personne, a)) return true;
        }
        return false;
    }

    /**
     * Quatre yeux seuls, sans contrôle de rôle : le valideur n'est aucun des auteurs, sauf pour
     * l'administrateur. Un auteur inconnu ({@code null}) ne bloque pas.
     */
    public static boolean respecteQuatreYeux(Authentication auth, Utilisateur valideur, Utilisateur... auteurs) {
        return estAdmin(auth) || !estAuteur(valideur, auteurs);
    }

    /**
     * Quatre yeux d'une décision prise par intérim : ni l'intérimaire ni le titulaire n'est auteur.
     * L'administrateur n'a pas d'exception : il agit au nom d'un autre.
     */
    public static boolean respecteQuatreYeuxParInterim(Utilisateur interimaire, Utilisateur titulaire,
                                                       Utilisateur... auteurs) {
        return !estAuteur(interimaire, auteurs) && !estAuteur(titulaire, auteurs);
    }

    /**
     * Valider ou rejeter ce que d'autres ont saisi dans le domaine : rôle de valideur du domaine
     * ({@link #peutValider}) et quatre yeux ({@link #respecteQuatreYeux}).
     */
    public static boolean peutValiderDemandeDe(Authentication auth, String domaine,
                                               Utilisateur valideur, Utilisateur... auteurs) {
        return peutValider(auth, domaine) && respecteQuatreYeux(auth, valideur, auteurs);
    }

    private static boolean aUnDe(Authentication auth, String... roles) {
        if (roles == null) return false;
        for (String r : roles) {
            if (aRole(auth, r)) return true;
        }
        return false;
    }

    // ── Utilisateurs (rôles en base) ─────────────────────────────────────────

    /** Le compte a le rôle en base, éventuellement composé (chacun de ses rôles). */
    public static boolean compteARole(Utilisateur u, String role) {
        if (u == null || u.getRoles() == null || role == null || role.isBlank()) return false;
        for (String r : role.split("\\" + ET)) {
            String nom = r.trim();
            if (u.getRoles().stream().noneMatch(x -> x.getRole() != null && nom.equals(x.getRole().trim()))) {
                return false;
            }
        }
        return true;
    }

    // ── Rôle AUDIT : indépendant des rôles opérationnels ─────────────────────

    /**
     * L'audit contrôle les opérations : il ne peut pas en être acteur. Le rôle AUDIT ne se cumule
     * qu'avec USER.
     *
     * @throws IllegalArgumentException si AUDIT est attribué avec un autre rôle
     */
    public static void verifierCumulAudit(Collection<Role> roles) {
        if (roles == null) return;
        List<String> noms = roles.stream()
                .map(r -> r.getRole() == null ? "" : r.getRole().trim())
                .toList();
        if (!noms.contains(AUDIT)) return;
        String autres = noms.stream()
                .filter(n -> !n.isEmpty() && !AUDIT.equals(n) && !USER.equals(n))
                .sorted()
                .collect(Collectors.joining(", "));
        if (!autres.isEmpty()) {
            throw new IllegalArgumentException("Le rôle AUDIT ne se cumule qu'avec USER : retirez "
                    + autres + ", ou retirez AUDIT.");
        }
    }

    // ── Rôle ADMIN : réservé aux administrateurs ─────────────────────────────

    public static boolean estRoleAdmin(Role r) {
        if (r == null || r.getRole() == null) return false;
        String nom = r.getRole().trim();
        return ADMIN.equalsIgnoreCase(nom) || ("ROLE_" + ADMIN).equalsIgnoreCase(nom);
    }

    public static boolean estCompteAdmin(Utilisateur u) {
        return u != null && u.getRoles() != null && u.getRoles().stream().anyMatch(Habilitations::estRoleAdmin);
    }
}
