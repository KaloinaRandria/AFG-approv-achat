package afg.achat.afgApprovAchat.model.audit;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Trace d'un fichier extrait par l'audit : qui, quand, quoi (table {@code journal_extraction},
 * script scriptSQL/PROD/29). Jamais modifiée ni supprimée : pas de setter, et la base refuse
 * l'UPDATE et le DELETE au login de l'application.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "journal_extraction")
public class JournalExtraction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_journal_extraction")
    private Long id;

    @Column(name = "date_extraction", nullable = false)
    private LocalDateTime dateExtraction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_utilisateur", nullable = false)
    private Utilisateur utilisateur;

    @Enumerated(EnumType.STRING)
    @Column(name = "type_extraction", nullable = false, length = 30)
    private TypeExtraction type;

    /** Numéro de la demande pour un dossier ; {@code null} pour une liste. */
    @Column(name = "reference", length = 50)
    private String reference;

    /** Filtres appliqués, en clair ; {@code null} : liste complète. */
    @Column(name = "filtres", columnDefinition = "TEXT")
    private String filtres;

    @Column(name = "nb_lignes", nullable = false)
    private Integer nbLignes;

    @Column(name = "nom_fichier", nullable = false)
    private String nomFichier;

    /** SHA-256 du fichier remis : prouve qu'un fichier présenté plus tard n'a pas été modifié. */
    @Column(name = "empreinte", nullable = false, length = 64)
    private String empreinte;
}
