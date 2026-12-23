package afg.achat.afgApprovAchat.model.demande;

import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.DocumentEnDevise;
import afg.achat.afgApprovAchat.model.util.ModeTraitement;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.util.TypeDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.util.IdGenerator;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
// Seules les colonnes modifiées sont écrites : une saisie (prix, priorité…) enregistrée en même temps
// qu'une décision ne remet pas l'ancien statut.
@org.hibernate.annotations.DynamicUpdate
@Entity
@Table(name = "demande_mere")
@SequenceGenerator(
        name = "demande_mere_id_demande_mere_seq",
        sequenceName = "demande_mere_id_demande_mere_seq",
        allocationSize = 1
)
public class DemandeMere implements DocumentEnDevise {
    @Id
    @Column(name = "id_demande_mere")
    String id;
    @ManyToOne @JoinColumn(name = "id_demandeur", referencedColumnName = "id_utilisateur")
    Utilisateur demandeur;
    @Column(name = "date_demande")
    LocalDateTime dateDemande;
    @Column(name = "date_sortie") //date prevue livraison
    LocalDateTime dateSortie;


    @Enumerated(EnumType.STRING)
    @Column(name = "nature_demande")
    NatureDemande natureDemande;

    /** Détermine le circuit de validation ; {@code null} pour les demandes antérieures (circuit standard). */
    @Enumerated(EnumType.STRING)
    @Column(name = "type_demande")
    TypeDemande typeDemande;

    @Column(name = "description", columnDefinition = "TEXT")
    String description;

    @Column(name = "motif_evoque", columnDefinition = "TEXT")
    String motifEvoque;

    @Enumerated(EnumType.STRING)
    PrioriteDemande priorite;

    @ManyToOne
    @JoinColumn(name = "id_centre_budgetaire", referencedColumnName = "id_centre_budgetaire")
    CentreBudgetaire centreBudgetaire;

    @Column(name = "total_prix")
    Double totalPrix;

    int statut;

    private Boolean viaCodep = false;

    @Enumerated(EnumType.STRING)
    @Column(name="etat_livraison")
    EtatLivraison etatLivraison = EtatLivraison.NON_LIVREE;

    @Column(name = "code_provisoire")
    String codeProvisoire;

    @Column(name = "total_estime")
    Double totalEstime;

    @ManyToOne @JoinColumn(name = "id_mode_traitement", referencedColumnName = "id_mode_traitement")
    ModeTraitement modeTraitement;

    // ── Devise (choisie par les Moyens Généraux à leur étape ; ariary par défaut) ──
    @ManyToOne @JoinColumn(name = "id_devise", referencedColumnName = "id_devise")
    Devise devise;
    /** Cours de la devise en ariary quand elle a été choisie ; figé après l'étape M.G. */
    @Column(name = "taux_change")
    Double tauxChange;
    @Column(name = "date_taux")
    LocalDateTime dateTaux;

    // ── Contre-valeurs en ariary (monnaie de référence), recalculées à chaque enregistrement ──
    /** {@link #totalEstime} en ariary, au cours de la demande. */
    @Column(name = "total_estime_ariary")
    Double totalEstimeAriary;
    /** {@link #totalPrix} en ariary, au cours de la demande. */
    @Column(name = "total_prix_ariary")
    Double totalPrixAriary;

    @PrePersist
    @PreUpdate
    void calculerContreValeursAriary() {
        totalEstimeAriary = contreValeurAriary(totalEstime);
        totalPrixAriary = contreValeurAriary(totalPrix);
    }

    /**
     * Suivi opérationnel après la validation finale. Il ne fait pas partie du
     * workflow de validation : une demande reste donc VALIDEE après son envoi
     * manuel à la finance.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "statut_transmission_finance")
    StatutTransmissionFinance statutTransmissionFinance = StatutTransmissionFinance.NON_CONCERNEE;

    @ManyToOne
    @JoinColumn(name = "id_transmis_finance_par", referencedColumnName = "id_utilisateur")
    Utilisateur transmisFinancePar;

    @Column(name = "date_transmission_finance")
    LocalDateTime dateTransmissionFinance;

    @Column(name = "commentaire_transmission_finance", columnDefinition = "TEXT")
    String commentaireTransmissionFinance;

    @OneToOne(mappedBy = "demande", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private afg.achat.afgApprovAchat.model.paiement.PaiementDirect paiementDirect;

    // ── Annulation après validation (statut ANNULEE) ──
    @Column(name = "motif_annulation", columnDefinition = "TEXT")
    String motifAnnulation;

    @ManyToOne
    @JoinColumn(name = "id_annule_par", referencedColumnName = "id_utilisateur")
    Utilisateur annulePar;

    @Column(name = "date_annulation")
    LocalDateTime dateAnnulation;


    public enum PrioriteDemande {
        P2,
        P1,
        P0
    }
    public enum NatureDemande {
        OPEX,
        CAPEX
    }

    public enum EtatLivraison {
        NON_LIVREE,       // Aucun BS encore
        EN_COURS_SORTIE,  // Au moins 1 BS confirmé, reste des lignes
        SOLDEE            // Toutes les lignes sorties
    }

    public enum StatutTransmissionFinance {
        NON_CONCERNEE,
        A_TRANSMETTRE,
        TRANSMISE_FINANCE,
        PAYEE,
        /** Demande annulée avant paiement ; transmise à la Finance si dateTransmissionFinance est renseignée. */
        ANNULEE
    }

    public void setId(IdGenerator idGenerator) {
        this.id = idGenerator.generateId("DM","demande_mere_id_demande_mere_seq");
    }

    public void setDateDemande(String dateDemande) {
        this.dateDemande = LocalDateTime.parse(dateDemande);
    }
    public void setDateSortie(String dateSortie) {
        this.dateSortie = LocalDateTime.parse(dateSortie);
    }
    public DemandeMere(String dateDemande, String dateSortie) {
        this.setDateDemande(dateDemande);
        this.setDateSortie(dateSortie);
    }

    /** Type utilisé pour le circuit : jamais {@code null}. */
    public TypeDemande getTypeDemandeEffectif() {
        return TypeDemande.ouStandard(typeDemande);
    }

    /** Enregistrée par le demandeur mais pas encore soumise : seul lui la voit et la modifie. */
    public boolean estBrouillon() {
        return this.statut == StatutDemande.BROUILLON;
    }

    public boolean estDemandeur(Utilisateur utilisateur) {
        return utilisateur != null && demandeur != null && demandeur.getId() == utilisateur.getId();
    }

    /**
     * Demande envoyée au CODEP et dont le comité a déjà décidé favorablement : elle a repris
     * le circuit après la décision CODEP (Contrôleur, DFC, SG) ou elle est validée.
     */
    public boolean isValideeParCodep() {
        return Boolean.TRUE.equals(viaCodep)
                && (statut == StatutDemande.VALIDATION_N2
                    || statut == StatutDemande.VALIDATION_N3
                    || statut == StatutDemande.VALIDATION_N4
                    || statut == StatutDemande.VALIDE);
    }

    /** Demande envoyée au CODEP puis refusée (par le comité ou à une étape suivante). */
    public boolean isRefuseeApresCodep() {
        return Boolean.TRUE.equals(viaCodep) && statut == StatutDemande.REFUSE;
    }

    public boolean getDecisionViaCodep(Boolean isCodepWorkflow) {
        // Si la demande est validée et qu'elle est dans le workflow CODEP
        if (this.statut == StatutDemande.VALIDE && isCodepWorkflow) {
            return true;
        }

        // Ou si le statut indique directement que CODEP a pris la décision
        if (this.statut == StatutDemande.DECISION_CODEP) {
            return true;
        }

        return false;
    }
}
