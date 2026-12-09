package afg.achat.afgApprovAchat.model.parametre;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Paramètre de l'application modifiable par l'administrateur (table {@code parametre_application},
 * script scriptSQL/PROD/22). Clé / valeur : un nouveau paramètre = une constante de {@link Code}
 * et sa ligne initiale dans un script SQL.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "parametre_application")
public class ParametreApplication {

    /** Codes des paramètres, enregistrés en base : ne pas les renommer. */
    public enum Code {
        /** Mentions légales en bas des documents imprimés, une ligne de texte par ligne affichée. */
        PIED_DE_PAGE_DOCUMENT
    }

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "code", length = 50)
    private Code code;

    @Column(name = "valeur", nullable = false, columnDefinition = "TEXT")
    private String valeur;

    @Column(name = "date_modification", nullable = false)
    private LocalDateTime dateModification;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_modifie_par")
    private Utilisateur modifiePar;

    public ParametreApplication(Code code, String valeur) {
        this.code = code;
        this.valeur = valeur;
    }
}
