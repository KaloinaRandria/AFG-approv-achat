package afg.achat.afgApprovAchat.model.perdiem;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Dernier numéro d'ordre de mission attribué dans l'année (numérotation NNN/AA, repart à 001 chaque année). */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "compteur_ordre_mission")
public class CompteurOrdreMission {

    @Id
    @Column(name = "annee")
    Integer annee;

    @Column(name = "dernier_numero", nullable = false)
    int dernierNumero;
}
