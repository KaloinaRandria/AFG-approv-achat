package afg.achat.afgApprovAchat.model.perdiem;

/** Civilité imprimée sur l'ordre de mission. Les noms sont enregistrés en base : ne pas les renommer. */
public enum Civilite {
    MONSIEUR("Monsieur"),
    MADAME("Madame");

    private final String libelle;

    Civilite(String libelle) { this.libelle = libelle; }

    public String getLibelle() { return libelle; }
}
