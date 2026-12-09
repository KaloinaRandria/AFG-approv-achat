package afg.achat.afgApprovAchat.model.bonCommande;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Dernier numéro de bon de commande attribué dans l'année (numérotation JJMMAAAA-n, repart à 1 chaque
 * année). Incrémenté par {@link afg.achat.afgApprovAchat.service.util.IdGenerator#getNextNumeroBC()}.
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "compteur_bc")
public class CompteurBonCommande {

    @Id
    @Column(name = "annee")
    Integer annee;

    @Column(name = "dernier_numero", nullable = false)
    int dernierNumero;
}
