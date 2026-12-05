package afg.achat.afgApprovAchat.model.perdiem;

import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Un paiement du per diem d'une mission, réglé par la Finance : l'avance à l'émission de l'ordre de
 * mission, puis le complément (mission prolongée) ou le reversement du trop-perçu (mission écourtée
 * ou annulée après le paiement de l'avance).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "paiement_mission")
public class PaiementMission {

    /** Les noms des constantes sont enregistrés en base : ne pas les renommer. */
    public enum Type {
        AVANCE("Avance", true),
        COMPLEMENT("Complément", true),
        REVERSEMENT("Reversement du trop-perçu", false);

        private final String libelle;
        /** La banque paie le missionnaire ({@code false} : le missionnaire rembourse la banque). */
        private final boolean versement;

        Type(String libelle, boolean versement) {
            this.libelle = libelle;
            this.versement = versement;
        }

        public String getLibelle() { return libelle; }

        public boolean estUnVersement() { return versement; }
    }

    public enum Statut {
        A_REGLER("À régler", "bg-warning text-dark"),
        REGLE("Réglé", "bg-success"),
        ANNULE("Annulé", "bg-secondary");

        private final String libelle;
        private final String badge;

        Statut(String libelle, String badge) {
            this.libelle = libelle;
            this.badge = badge;
        }

        public String getLibelle() { return libelle; }

        public String getBadge() { return badge; }
    }

    /** Modes de règlement [à confirmer avec la Finance]. */
    public enum ModeReglement {
        VIREMENT("Virement"),
        CHEQUE("Chèque"),
        ESPECES("Espèces"),
        MOBILE_MONEY("Mobile money");

        private final String libelle;

        ModeReglement(String libelle) { this.libelle = libelle; }

        public String getLibelle() { return libelle; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_paiement_mission")
    Integer id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_mission", referencedColumnName = "id_mission", nullable = false)
    Mission mission;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    Type type;

    @Column(name = "montant", nullable = false, precision = 15, scale = 2)
    BigDecimal montant;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_devise", referencedColumnName = "id_devise", nullable = false)
    Devise devise;

    @Enumerated(EnumType.STRING)
    @Column(name = "statut", nullable = false, length = 20)
    Statut statut = Statut.A_REGLER;

    @Column(name = "date_creation", nullable = false)
    LocalDateTime dateCreation;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode_reglement", length = 20)
    ModeReglement modeReglement;

    @Column(name = "reference", length = 100)
    String reference;

    @Column(name = "date_reglement")
    LocalDate dateReglement;

    @ManyToOne
    @JoinColumn(name = "id_regle_par", referencedColumnName = "id_utilisateur")
    Utilisateur reglePar;

    @Column(name = "commentaire", columnDefinition = "TEXT")
    String commentaire;

    public PaiementMission(Mission mission, Type type, BigDecimal montant, Devise devise) {
        this.mission = mission;
        this.type = type;
        this.montant = montant;
        this.devise = devise;
        this.statut = Statut.A_REGLER;
        this.dateCreation = LocalDateTime.now();
    }

    public boolean estARegler() {
        return statut == Statut.A_REGLER;
    }
}
