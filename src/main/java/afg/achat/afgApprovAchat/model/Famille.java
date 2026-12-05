package afg.achat.afgApprovAchat.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.search.mapper.pojo.mapping.definition.annotation.FullTextField;
import org.hibernate.search.mapper.pojo.mapping.definition.annotation.Indexed;
import org.hibernate.search.mapper.pojo.mapping.definition.annotation.KeywordField;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "famille")
@Indexed
public class Famille {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) @Column(name = "id_famille")
    int id;

    @FullTextField(analyzer = "french")
    @KeywordField(name = "description_kw", normalizer = "lowercase")
    String description;
    @ManyToOne @JoinColumn(name = "id_sous_famille" , referencedColumnName = "id_famille")
    Famille sousFamille;

    /**
     * Matériel informatique : la sortie de stock de ses articles est faite par l'IT, pas par les
     * Moyens Généraux ({@link afg.achat.afgApprovAchat.service.securite.DomaineSortie}). Se règle
     * dans l'écran des familles.
     */
    @Column(name = "materiel_informatique", nullable = false)
    boolean materielInformatique;

    public Famille(String description) {
        this.setDescription(description);
    }
}
