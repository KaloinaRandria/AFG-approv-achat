package afg.achat.afgApprovAchat.model.audit;

/** Données extraites par l'audit. Noms enregistrés en base (journal_extraction) : ne pas les renommer. */
public enum TypeExtraction {
    DEMANDES("Demandes", "demandes", "/demande/list"),
    PAIEMENTS_DIRECTS("Paiements directs", "paiements-directs", "/demande/paiements-directs"),
    BONS_COMMANDE("Bons de commande", "bons-commande", "/bon-commande/list"),
    BONS_LIVRAISON("Bons de livraison", "bons-livraison", "/bonlivraison/list"),
    BONS_SORTIE("Bons de sortie", "bons-sortie", "/bon-sortie/list"),
    INVENTAIRES("Inventaires", "inventaires", "/stock/inventaires"),
    ETAT_STOCK("État de stock", "etat-stock", "/stock/etat-stock"),
    ARTICLES("Articles", "articles", "/article/list"),
    FOURNISSEURS("Fournisseurs", "fournisseurs", "/fournisseur/list"),
    MISSIONS("Missions", "missions", "/mission/liste"),
    UTILISATEURS("Utilisateurs", "utilisateurs", "/user/list"),
    PISTE_AUDIT("Piste d'audit", "piste", "/audit/piste"),
    CONNEXIONS("Connexions", "connexions", "/audit/connexions"),
    CONTROLES("Contrôles", "controles", "/audit/controles"),
    DOSSIER_DEMANDE("Dossier d'une demande", "dossier-demande", "/demande/list");

    private final String libelle;
    private final String code;
    private final String page;

    TypeExtraction(String libelle, String code, String page) {
        this.libelle = libelle;
        this.code = code;
        this.page = page;
    }

    public String getLibelle() { return libelle; }

    /** Dernier segment de l'adresse d'extraction, repris dans le nom du fichier. */
    public String getCode() { return code; }

    /** Page de la liste extraite. */
    public String getPage() { return page; }
}
