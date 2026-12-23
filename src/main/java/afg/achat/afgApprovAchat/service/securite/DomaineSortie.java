package afg.achat.afgApprovAchat.service.securite;

import afg.achat.afgApprovAchat.model.Article;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import org.springframework.security.core.Authentication;

import java.util.EnumSet;
import java.util.Set;

/**
 * Qui sort un article du stock (bons de sortie) : l'IT pour le matériel informatique (article d'une
 * famille cochée « matériel informatique »), les Moyens Généraux pour tout le reste.
 *
 * <p>Une demande peut mélanger les deux : chaque service sort ses propres lignes. Règle unique de
 * l'application : les contrôleurs calculent les domaines de l'utilisateur ici, les services ne
 * proposent et n'acceptent que les lignes de ces domaines.</p>
 * <ul>
 *   <li>{@link #geres} : sortir et annuler (rôle {@code MOYENS_GENERAUX} et/ou {@code IT}) ;</li>
 *   <li>{@link #visibles} : consulter les bons de sortie et les sorties à faire (en plus,
 *       l'administrateur voit tout).</li>
 * </ul>
 */
public enum DomaineSortie {

    MOYENS_GENERAUX(Habilitations.MG, "Moyens Généraux"),
    IT(Habilitations.IT, "IT");

    /** Tous les domaines (administrateur, compteurs globaux). */
    public static final Set<DomaineSortie> TOUS = Set.copyOf(EnumSet.allOf(DomaineSortie.class));

    private final String role;
    private final String libelle;

    DomaineSortie(String role, String libelle) {
        this.role = role;
        this.libelle = libelle;
    }

    /** Rôle (nom en base, sans ROLE_) qui fait les sorties du domaine. */
    public String getRole() { return role; }

    /** Service qui fait les sorties : « Moyens Généraux », « IT ». */
    public String getLibelle() { return libelle; }

    /** Domaine de l'article : IT si sa famille est du matériel informatique ; sans famille : Moyens Généraux. */
    public static DomaineSortie de(Article article) {
        return article != null && article.getFamille() != null && article.getFamille().isMaterielInformatique()
                ? IT : MOYENS_GENERAUX;
    }

    public static DomaineSortie de(DemandeFille ligne) {
        return de(ligne == null ? null : ligne.getArticle());
    }

    /** Domaines dont l'utilisateur fait les sorties (création et annulation des bons de sortie). */
    public static Set<DomaineSortie> geres(Authentication auth) {
        Set<DomaineSortie> domaines = EnumSet.noneOf(DomaineSortie.class);
        for (DomaineSortie d : values()) {
            if (Habilitations.aRole(auth, d.role)) domaines.add(d);
        }
        return domaines;
    }

    /** Domaines dont l'utilisateur consulte les sorties : les siens, tous pour l'administrateur et l'audit. */
    public static Set<DomaineSortie> visibles(Authentication auth) {
        return Habilitations.estAdmin(auth) || Habilitations.estAudit(auth) ? TOUS : geres(auth);
    }

    /** La ligne fait partie des domaines indiqués. */
    public static boolean concerne(DemandeFille ligne, Set<DomaineSortie> domaines) {
        return domaines != null && domaines.contains(de(ligne));
    }
}
