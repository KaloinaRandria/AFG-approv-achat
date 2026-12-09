package afg.achat.afgApprovAchat.model.perdiem;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Catégorie de personnel d'un poste, pour proposer la catégorie d'une mission (barème des per diem).
 *
 * <p>Table du schéma {@code public} de l'appli achat, et non colonne de {@code referentiel.poste} :
 * le schéma {@code referentiel} est partagé avec AFG-process et la catégorie ne sert qu'au per diem
 * (cf. docs/plan-migration-referentiel.md). La clé est l'identifiant du poste (au plus une catégorie
 * par poste) ; pas d'association JPA vers {@code Poste} pour ne pas charger le référentiel inutilement.</p>
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "poste_categorie_personnel")
public class PosteCategoriePersonnel {

    @Id
    @Column(name = "id_poste")
    Integer idPoste;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_categorie_personnel", referencedColumnName = "id_categorie_personnel", nullable = false)
    CategoriePersonnel categorie;
}
