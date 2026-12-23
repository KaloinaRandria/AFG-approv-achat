package afg.achat.afgApprovAchat.model.perdiem;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Une décision du circuit d'une mission (historique affiché sur la fiche) : soumission par le
 * RH MAKER, approbation, refus ou renvoi au RH MAKER.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "validation_mission")
public class ValidationMission {

    /** Les noms des constantes sont enregistrés en base : ne pas les renommer. */
    public enum Decision {
        SOUMISSION("Soumise au DRH", "fa-paper-plane", "text-primary"),
        APPROBATION("Approuvée", "fa-check-circle", "text-success"),
        REFUS("Refusée", "fa-times-circle", "text-danger"),
        RENVOI("Renvoyée au RH pour correction", "fa-undo", "text-warning"),
        PAIEMENT("Paiement enregistré", "fa-money-bill-wave", "text-success"),
        REGULARISATION("Décompte de retour saisi", "fa-balance-scale", "text-primary"),
        ANNULATION("Mission annulée", "fa-ban", "text-danger");

        private final String libelle;
        private final String icone;
        private final String couleur;

        Decision(String libelle, String icone, String couleur) {
            this.libelle = libelle;
            this.icone = icone;
            this.couleur = couleur;
        }

        public String getLibelle() { return libelle; }

        public String getIcone() { return icone; }

        public String getCouleur() { return couleur; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_validation_mission")
    Integer id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_mission", referencedColumnName = "id_mission", nullable = false)
    Mission mission;

    /** Étape (statut de la mission) à laquelle la décision a été prise. */
    @Enumerated(EnumType.STRING)
    @Column(name = "etape", nullable = false, length = 20)
    EtapeMission etape;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 20)
    Decision decision;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_acteur", referencedColumnName = "id_utilisateur", nullable = false)
    Utilisateur acteur;

    /** Personne remplacée par l'acteur (intérim) ; {@code null} = décision prise en son nom. */
    @ManyToOne
    @JoinColumn(name = "id_titulaire", referencedColumnName = "id_utilisateur")
    Utilisateur titulaire;

    @Column(name = "date_decision", nullable = false)
    LocalDateTime dateDecision;

    @Column(name = "commentaire", columnDefinition = "TEXT")
    String commentaire;

    public ValidationMission(Mission mission, EtapeMission etape, Decision decision, Utilisateur acteur, String commentaire) {
        this(mission, etape, decision, acteur, null, commentaire);
    }

    public ValidationMission(Mission mission, EtapeMission etape, Decision decision, Utilisateur acteur,
                             Utilisateur titulaire, String commentaire) {
        this.mission = mission;
        this.etape = etape;
        this.decision = decision;
        this.acteur = acteur;
        this.titulaire = titulaire;
        this.commentaire = commentaire;
        this.dateDecision = LocalDateTime.now();
    }
}
