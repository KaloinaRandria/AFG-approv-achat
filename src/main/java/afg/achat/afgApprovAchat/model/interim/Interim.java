package afg.achat.afgApprovAchat.model.interim;

import afg.achat.afgApprovAchat.model.Referentiel;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Intérim des validations : l'intérimaire décide à la place du titulaire du {@code dateDebut} au
 * {@code dateFin}, bornes incluses (script 33, plan {@code docs/plan-interim.md}).
 *
 * <p>Déclaré par le titulaire ou par IT + MAKER, il ne vaut qu'une fois validé par une autre personne
 * (IT + CHECKER). Une ligne n'est jamais supprimée : une fin anticipée est une révocation. Les personnes
 * et les dates ne se modifient pas : le login de l'application n'en a pas le droit.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "interim", schema = Referentiel.SCHEMA)
public class Interim {

    /** Les noms des constantes sont enregistrés en base : ne pas les renommer. */
    public enum Statut { EN_ATTENTE, VALIDE, REFUSE, REVOQUE }

    /** Application où l'intérim a été saisi. */
    public enum Source {
        ACHAT("AFG-PROCURE"),
        RH("Congé (afg-rh)");

        private final String libelle;
        Source(String libelle) { this.libelle = libelle; }
        public String getLibelle() { return libelle; }
    }

    /** Statut affiché : celui de la ligne, précisé par les dates quand l'intérim est validé. */
    public enum Etat {
        EN_ATTENTE("En attente", "bg-warning text-dark"),
        A_VENIR("À venir", "bg-info text-dark"),
        EN_COURS("En cours", "bg-success"),
        TERMINE("Terminé", "bg-secondary"),
        REFUSE("Refusé", "bg-danger"),
        REVOQUE("Révoqué", "bg-dark");

        private final String libelle;
        private final String badge;

        Etat(String libelle, String badge) {
            this.libelle = libelle;
            this.badge = badge;
        }

        public String getLibelle() { return libelle; }
        public String getBadge() { return badge; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_interim")
    private Integer id;

    /** Personne remplacée. */
    @ManyToOne(optional = false)
    @JoinColumn(name = "id_titulaire", referencedColumnName = "id_utilisateur", nullable = false, updatable = false)
    private Utilisateur titulaire;

    /** Personne qui décide à sa place. */
    @ManyToOne(optional = false)
    @JoinColumn(name = "id_interimaire", referencedColumnName = "id_utilisateur", nullable = false, updatable = false)
    private Utilisateur interimaire;

    @Column(name = "date_debut", nullable = false, updatable = false)
    private LocalDate dateDebut;

    /** Dernier jour, compris. */
    @Column(name = "date_fin", nullable = false, updatable = false)
    private LocalDate dateFin;

    @Column(name = "motif", nullable = false, updatable = false)
    private String motif;

    @Enumerated(EnumType.STRING)
    @Column(name = "statut", nullable = false, length = 20)
    private Statut statut = Statut.EN_ATTENTE;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 10, updatable = false)
    private Source source = Source.ACHAT;

    /** Auteur de la déclaration ; {@code null} si l'intérim vient d'afg-rh. */
    @ManyToOne
    @JoinColumn(name = "id_saisi_par", referencedColumnName = "id_utilisateur", updatable = false)
    private Utilisateur saisiPar;

    @Column(name = "date_saisie", nullable = false, updatable = false)
    private LocalDateTime dateSaisie;

    @ManyToOne
    @JoinColumn(name = "id_decide_par", referencedColumnName = "id_utilisateur")
    private Utilisateur decidePar;

    @Column(name = "date_decision")
    private LocalDateTime dateDecision;

    /** Motif du refus. */
    @Column(name = "commentaire_decision", length = 500)
    private String commentaireDecision;

    @ManyToOne
    @JoinColumn(name = "id_revoque_par", referencedColumnName = "id_utilisateur")
    private Utilisateur revoquePar;

    @Column(name = "date_revocation")
    private LocalDateTime dateRevocation;

    @Column(name = "motif_revocation", length = 500)
    private String motifRevocation;

    public boolean estEnAttente() {
        return statut == Statut.EN_ATTENTE;
    }

    public Etat etatLe(LocalDate jour) {
        return switch (statut) {
            case EN_ATTENTE -> Etat.EN_ATTENTE;
            case REFUSE -> Etat.REFUSE;
            case REVOQUE -> Etat.REVOQUE;
            case VALIDE -> jour.isBefore(dateDebut) ? Etat.A_VENIR
                    : jour.isAfter(dateFin) ? Etat.TERMINE : Etat.EN_COURS;
        };
    }
}
