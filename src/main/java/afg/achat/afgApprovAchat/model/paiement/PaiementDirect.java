package afg.achat.afgApprovAchat.model.paiement;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.util.FormatNumber;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "paiement_direct")
public class PaiementDirect {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_paiement_direct")
    private Long id;

    @OneToOne
    @JoinColumn(name = "id_demande_mere", referencedColumnName = "id_demande_mere", nullable = false, unique = true)
    private DemandeMere demande;

    @Enumerated(EnumType.STRING)
    @Column(name = "statut")
    private StatutPaiementDirect statut = StatutPaiementDirect.A_TRANSMETTRE;

    /** Montant attendu (total de la demande), dans la devise de la demande. */
    @Column(name = "montant")
    private Double montant;

    // ── Règlement saisi par la Finance (vide pour les paiements antérieurs au script 20) ──

    /** Devise du paiement : celle de la demande. */
    @ManyToOne
    @JoinColumn(name = "id_devise", referencedColumnName = "id_devise")
    private Devise devise;

    /** Montant payé, dans {@link #devise}. */
    @Column(name = "montant_paye")
    private Double montantPaye;

    /** Cours de la devise en ariary retenu par la Finance au paiement (1 pour l'ariary). */
    @Column(name = "taux_change")
    private Double tauxChange;

    @Column(name = "date_taux")
    private LocalDate dateTaux;

    /** Montant payé en ariary : {@code montantPaye × tauxChange}, au centime. */
    @Column(name = "montant_paye_ariary")
    private Double montantPayeAriary;

    @ManyToOne
    @JoinColumn(name = "id_transmis_par", referencedColumnName = "id_utilisateur")
    private Utilisateur transmisPar;

    @Column(name = "date_transmission")
    private LocalDateTime dateTransmission;

    @ManyToOne
    @JoinColumn(name = "id_paye_par", referencedColumnName = "id_utilisateur")
    private Utilisateur payePar;

    @Column(name = "date_paiement")
    private LocalDateTime datePaiement;

    @Column(name = "commentaire_transmission", columnDefinition = "TEXT")
    private String commentaireTransmission;

    @Column(name = "commentaire_paiement", columnDefinition = "TEXT")
    private String commentairePaiement;

    // ── Annulation demandée par les Moyens Généraux après transmission (vidée si la Finance refuse) ──

    @ManyToOne
    @JoinColumn(name = "id_annulation_demandee_par", referencedColumnName = "id_utilisateur")
    private Utilisateur annulationDemandeePar;

    @Column(name = "date_annulation_demandee")
    private LocalDateTime dateAnnulationDemandee;

    @Column(name = "motif_annulation_demandee", columnDefinition = "TEXT")
    private String motifAnnulationDemandee;

    /** La Finance doit confirmer ou refuser l'annulation : le paiement est bloqué. */
    public boolean isAnnulationEnAttente() {
        return statut == StatutPaiementDirect.TRANSMISE_FINANCE && dateAnnulationDemandee != null;
    }

    /** Code de la devise du paiement ; l'ariary si aucune n'est enregistrée. */
    public String getCodeDevise() {
        return devise != null && devise.getAcronyme() != null ? devise.getAcronyme() : Devise.CODE_REFERENCE;
    }

    /** Le taux a été saisi par la Finance (faux pour un paiement antérieur au script 20). */
    public boolean isReglementSaisi() {
        return tauxChange != null && montantPaye != null;
    }

    /**
     * Résumé du règlement : « 12 000,00 EUR au cours de 5 029,58 MGA du 05/12/2026, soit
     * 60 354 960,00 MGA » ; « 1 250 000,00 MGA » pour l'ariary ; vide sans règlement saisi.
     */
    public String getLibelleReglement() {
        if (!isReglementSaisi()) return "";
        String code = getCodeDevise();
        String paye = FormatNumber.montant(montantPaye, code);
        if (Devise.CODE_REFERENCE.equalsIgnoreCase(code)) return paye;
        return paye + " au cours de " + FormatNumber.cours(tauxChange) + " " + Devise.CODE_REFERENCE
                + (dateTaux != null ? " du " + dateTaux.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) : "")
                + ", soit " + FormatNumber.montant(montantPayeAriary, Devise.CODE_REFERENCE);
    }

    public enum StatutPaiementDirect {
        A_TRANSMETTRE,
        TRANSMISE_FINANCE,
        PAYEE,
        /** Demande annulée avant paiement : motif, auteur et date sont sur la demande. */
        ANNULE
    }
}
