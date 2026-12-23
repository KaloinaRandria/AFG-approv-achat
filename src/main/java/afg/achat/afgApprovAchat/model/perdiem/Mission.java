package afg.achat.afgApprovAchat.model.perdiem;

import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.Transport;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.util.IdGenerator;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Une mission d'un collaborateur : données de l'ordre de mission et calcul du per diem.
 *
 * <p>Le calcul est <b>figé</b> sur la mission : taux journalier, devise et barème appliqué sont
 * copiés du barème au moment du calcul, et la fonction du missionnaire est copiée de son poste.
 * Un changement ultérieur du barème ou du poste ne modifie donc pas une mission soumise.</p>
 *
 * <p>Le numéro d'ordre de mission ({@code numero_om}) et la date d'ordre arrivent au lot 4.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "mission")
public class Mission {

    public static final String VILLE_DEPART_PAR_DEFAUT = "Antananarivo";

    /** Préfixe de l'identifiant (MS00000001), comme DM, BC ou BL pour les autres documents. */
    public static final String PREFIXE_ID = "MS";
    /** Séquence qui fournit le numéro de l'identifiant (créée par le SERIAL d'origine). */
    public static final String SEQUENCE_ID = "mission_id_mission_seq";

    @Id
    @Column(name = "id_mission", length = 20)
    String id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_missionnaire", referencedColumnName = "id_utilisateur", nullable = false)
    Utilisateur missionnaire;

    /** Fonction copiée du poste du missionnaire (l'ordre de mission reste fidèle si le poste change). */
    @Column(name = "fonction_missionnaire")
    String fonctionMissionnaire;

    /** Catégorie de personnel : proposée depuis le poste, modifiable par le RH MAKER. */
    @ManyToOne
    @JoinColumn(name = "id_categorie_personnel", referencedColumnName = "id_categorie_personnel")
    CategoriePersonnel categorie;

    /** Civilité imprimée sur l'ordre de mission (« Madame RANAIVOSOA… »). */
    @Enumerated(EnumType.STRING)
    @Column(name = "civilite", length = 10)
    Civilite civilite;

    /** Auteur de la saisie : le RH MAKER. */
    @ManyToOne(optional = false)
    @JoinColumn(name = "id_saisi_par", referencedColumnName = "id_utilisateur", nullable = false)
    Utilisateur saisiPar;

    @Column(name = "ville_depart", length = 100)
    String villeDepart;

    @Column(name = "destination", nullable = false)
    String destination;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_zone_mission", referencedColumnName = "id_zone_mission", nullable = false)
    ZoneMission zone;

    @Column(name = "objet", nullable = false, columnDefinition = "TEXT")
    String objet;

    @Column(name = "date_depart_aller", nullable = false)
    LocalDate dateDepartAller;

    @Column(name = "date_arrivee_aller", nullable = false)
    LocalDate dateArriveeAller;

    @Column(name = "date_depart_retour", nullable = false)
    LocalDate dateDepartRetour;

    @Column(name = "date_arrivee_retour", nullable = false)
    LocalDate dateArriveeRetour;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_transport", referencedColumnName = "id_transport", nullable = false)
    Transport transport;

    /** Imputation budgétaire : facultative au lot 2, exigée avant le contrôle de gestion (lot 3). */
    @ManyToOne
    @JoinColumn(name = "id_centre_budgetaire", referencedColumnName = "id_centre_budgetaire")
    CentreBudgetaire centreBudgetaire;

    // ── Calcul figé ──────────────────────────────────────────────────────────

    /** Taux du barème appliqué (traçabilité). */
    @ManyToOne
    @JoinColumn(name = "id_bareme_per_diem", referencedColumnName = "id_bareme_per_diem")
    BaremePerDiem bareme;

    @Column(name = "taux_journalier", precision = 15, scale = 2)
    BigDecimal tauxJournalier;

    @ManyToOne
    @JoinColumn(name = "id_devise", referencedColumnName = "id_devise")
    Devise devise;

    @Column(name = "nb_jours")
    Integer nbJours;

    @Column(name = "montant_per_diem", precision = 15, scale = 2)
    BigDecimal montantPerDiem;

    /** Montant ou nombre de jours ajusté par le RH MAKER (lot 3). */
    @Column(name = "ajuste", nullable = false)
    boolean ajuste = false;

    @Column(name = "motif_ajustement", columnDefinition = "TEXT")
    String motifAjustement;

    // ── Suivi ────────────────────────────────────────────────────────────────

    @Enumerated(EnumType.STRING)
    @Column(name = "statut", nullable = false, length = 20)
    EtapeMission statut = EtapeMission.BROUILLON;

    @Column(name = "date_creation", nullable = false)
    LocalDateTime dateCreation;

    @Column(name = "date_soumission")
    LocalDateTime dateSoumission;

    // ── Ordre de mission (attribué à la validation S.G.) ─────────────────────

    /** Numéro imprimé, ex. « 093/26 ». */
    @Column(name = "numero_om", length = 10)
    String numeroOm;

    @Column(name = "annee_om")
    Integer anneeOm;

    @Column(name = "sequence_om")
    Integer sequenceOm;

    /** Date imprimée « Antananarivo, le … » : date de la validation S.G. */
    @Column(name = "date_ordre")
    LocalDate dateOrdre;

    /** Signataire de l'ordre de mission : le S.G. qui l'a validé. */
    @ManyToOne
    @JoinColumn(name = "id_signataire", referencedColumnName = "id_utilisateur")
    Utilisateur signataire;

    // ── Décompte de retour (régularisation) ──────────────────────────────────

    @Column(name = "date_depart_reelle")
    LocalDate dateDepartReelle;

    @Column(name = "date_retour_reelle")
    LocalDate dateRetourReelle;

    @Column(name = "nb_jours_reels")
    Integer nbJoursReels;

    /** Per diem dû au vu des dates réelles : nb de jours réels × taux journalier figé. */
    @Column(name = "montant_reel", precision = 15, scale = 2)
    BigDecimal montantReel;

    @ManyToOne
    @JoinColumn(name = "id_regularise_par", referencedColumnName = "id_utilisateur")
    Utilisateur regularisePar;

    @Column(name = "date_regularisation")
    LocalDateTime dateRegularisation;

    // ── Annulation ───────────────────────────────────────────────────────────

    @Column(name = "motif_annulation", columnDefinition = "TEXT")
    String motifAnnulation;

    @ManyToOne
    @JoinColumn(name = "id_annule_par", referencedColumnName = "id_utilisateur")
    Utilisateur annulePar;

    @Column(name = "date_annulation")
    LocalDateTime dateAnnulation;

    /** Attribue l'identifiant d'une nouvelle mission : MS + numéro sur 8 chiffres. */
    public void setId(IdGenerator idGenerator) {
        this.id = idGenerator.generateId(PREFIXE_ID, SEQUENCE_ID);
    }

    public void setId(String id) {
        this.id = id;
    }

    /** Le missionnaire est le S.G. : sa mission est validée par le D.G. à l'étape VALIDATION_SG. */
    public boolean missionnaireEstSG() {
        return Habilitations.compteARole(missionnaire, EtapeMission.VALIDATION_SG.getRoleRequis());
    }

    /** Rôle de qui agit à l'étape en cours de cette mission (D.G. au lieu du S.G. pour une mission du S.G.). */
    public String roleRequis() {
        return statut == null ? null : statut.roleRequisPour(missionnaireEstSG());
    }

    /** Qui agit à l'étape en cours de cette mission (libellé). */
    public String valideur() {
        return valideurDe(statut);
    }

    /** Qui agit à l'étape indiquée pour cette mission (libellé), par exemple dans l'historique. */
    public String valideurDe(EtapeMission etape) {
        return etape == null ? null : etape.valideurPour(missionnaireEstSG());
    }

    /** Fonction du signataire de l'ordre de mission. */
    public String fonctionSignataire() {
        return missionnaireEstSG() ? "Directeur Général" : "Secrétaire Général";
    }

    public boolean estBrouillon() {
        return statut == EtapeMission.BROUILLON;
    }

    /** L'ordre de mission est émis (numéroté, imprimable) et n'a pas été annulé. */
    public boolean estEmise() {
        return numeroOm != null && statut.estApresEmission();
    }

    /** Écart du décompte de retour : per diem réel − per diem payé (positif : complément ; négatif : reversement). */
    public BigDecimal ecartRegularisation() {
        if (montantReel == null || montantPerDiem == null) return null;
        return montantReel.subtract(montantPerDiem);
    }

    /** Numéro au format NNN/AA (ex. 93 en 2026 → « 093/26 »). */
    public static String formaterNumero(int sequence, int annee) {
        return String.format("%03d/%02d", sequence, annee % 100);
    }

    /**
     * Ville de destination pour les lignes de dates de l'ordre de mission : partie avant la virgule
     * de la destination, avec une majuscule initiale si elle est saisie tout en capitales
     * (« TULEAR, MADAGASCAR » → « Tulear »).
     */
    public String villeDestination() {
        if (destination == null) return null;
        String ville = destination.split(",")[0].trim();
        if (!ville.isEmpty() && ville.equals(ville.toUpperCase())) {
            StringBuilder sb = new StringBuilder();
            boolean debutMot = true;
            for (char c : ville.toLowerCase().toCharArray()) {
                sb.append(debutMot ? Character.toUpperCase(c) : c);
                debutMot = c == ' ' || c == '-' || c == '\'';
            }
            ville = sb.toString();
        }
        return ville;
    }

    /** Le per diem est calculé (taux trouvé dans le barème). */
    public boolean estCalculee() {
        return montantPerDiem != null && tauxJournalier != null && nbJours != null;
    }

    /** Période occupée par la mission : du départ aller à l'arrivée retour, bornes comprises. */
    public Periode periode() {
        return new Periode(dateDepartAller, dateArriveeRetour);
    }

    /** Période de mission, bornes comprises. */
    public record Periode(LocalDate debut, LocalDate fin) {
        public boolean recoupe(Periode autre) {
            return debut != null && fin != null && autre != null && autre.debut != null && autre.fin != null
                    && !debut.isAfter(autre.fin) && !autre.debut.isAfter(fin);
        }
    }
}
