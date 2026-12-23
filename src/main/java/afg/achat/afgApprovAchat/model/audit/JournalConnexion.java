package afg.achat.afgApprovAchat.model.audit;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Connexion, échec ou déconnexion (table {@code journal_connexion}, script scriptSQL/PROD/30).
 * Jamais modifiée ni supprimée : pas de setter, et la base refuse l'UPDATE et le DELETE au login
 * de l'application.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "journal_connexion")
public class JournalConnexion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_journal_connexion")
    private Long id;

    @Column(name = "date_evenement", nullable = false)
    private LocalDateTime date;

    @Enumerated(EnumType.STRING)
    @Column(name = "evenement", nullable = false, length = 20)
    private EvenementConnexion evenement;

    /** Adresse saisie ; {@code null} si ce n'en est pas une (un mot de passe tapé dans le mauvais champ). */
    @Column(name = "identifiant")
    private String identifiant;

    /** Compte correspondant ; {@code null} si l'adresse est inconnue de l'application. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_utilisateur")
    private Utilisateur utilisateur;

    /** Raison d'un échec. */
    @Column(name = "motif")
    private String motif;

    @Column(name = "adresse_ip", length = 64)
    private String adresseIp;

    @Column(name = "navigateur")
    private String navigateur;
}
