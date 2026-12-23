package afg.achat.afgApprovAchat.model.audit;

import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;

/** Domaines de la piste d'audit et des contrôles. Noms renvoyés par v_piste_audit (dernière version : script 33) : ne pas les renommer. */
public enum DomaineAudit {
    DEMANDE("Demandes", "/demande/fiche/"),
    FINANCE("Finance", "/demande/fiche/"),
    BON_COMMANDE("Bons de commande", "/bon-commande/"),
    LIVRAISON("Livraisons", "/bonlivraison/fiche/"),
    BON_SORTIE("Sorties de stock", "/bon-sortie/"),
    INVENTAIRE("Inventaires", "/stock/inventaire/"),
    MISSION("Missions", "/mission/"),
    BAREME("Barème des per diem", "/perdiem/bareme"),
    ARTICLE("Articles", "/article/list?code="),
    FOURNISSEUR("Fournisseurs", "/fournisseur/list?nom="),
    DEVISE("Cours des devises", "/devise/devise-pages"),
    COMPTE("Comptes et rôles", "/user/demandes"),
    INTERIM("Intérims", "/interim/gestion"),
    CONNEXION("Connexions", "/audit/connexions?texte="),
    PARAMETRE("Paramètres", null);

    private final String libelle;
    private final String adresse;

    DomaineAudit(String libelle, String adresse) {
        this.libelle = libelle;
        this.adresse = adresse;
    }

    public String getLibelle() { return libelle; }

    /** Adresse de la fiche de {@code cible}, ou de la page du domaine ; {@code null} si rien à ouvrir. */
    public String lien(String cible) {
        if (adresse == null) return null;
        boolean attendCible = adresse.endsWith("/") || adresse.endsWith("=");
        if (!attendCible) return adresse;
        return cible == null || cible.isBlank() ? null : adresse + UriUtils.encode(cible, StandardCharsets.UTF_8);
    }
}
