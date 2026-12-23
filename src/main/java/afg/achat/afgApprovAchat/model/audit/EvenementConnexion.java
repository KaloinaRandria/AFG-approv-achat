package afg.achat.afgApprovAchat.model.audit;

/** Événements du journal des connexions. Noms enregistrés en base (journal_connexion) : ne pas les renommer. */
public enum EvenementConnexion {
    CONNEXION("Connexion", "bg-success"),
    ECHEC("Échec", "bg-danger"),
    DECONNEXION("Déconnexion", "bg-secondary");

    private final String libelle;
    private final String badge;

    EvenementConnexion(String libelle, String badge) {
        this.libelle = libelle;
        this.badge = badge;
    }

    public String getLibelle() { return libelle; }

    public String getBadge() { return badge; }
}
