package afg.achat.afgApprovAchat.model.util;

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
@Entity
@Table(name = "devise")
public class Devise {
    /** Monnaie de référence : comptabilité, budget, stock et prix d'achat sont en ariary. */
    public static final String CODE_REFERENCE = "MGA";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY) @Column(name = "id_devise")
    int id;
    @Column(unique = true)
    String acronyme;
    String designation;
    /** Cours officiel, validé par la Finance ; 0 = pas encore de cours. */
    @Column(name = "cours_ariary")
    double coursAriary;
    /** Dernière validation du cours par la Finance, même à valeur inchangée. */
    @Column(name = "date_mise_a_jour")
    LocalDateTime dateMiseAJour;

    // ── Cours lu automatiquement, en attente de validation par la Finance (null = rien à valider) ──
    @Column(name = "cours_propose")
    Double coursPropose;
    @Column(name = "date_cours_propose")
    LocalDateTime dateCoursPropose;
    @Column(name = "source_cours_propose")
    String sourceCoursPropose;

    public Devise(String acronyme,String designation, String coursAriary, String dateMiseAJour) {
        this.setAcronyme(acronyme);
        this.setDesignation(designation);
        this.setCoursAriary(coursAriary);
        this.setDateMiseAJour(dateMiseAJour);
    }

    /** Cette devise est l'ariary. */
    public boolean estReference() {
        return CODE_REFERENCE.equalsIgnoreCase(acronyme);
    }

    public void effacerProposition() {
        coursPropose = null;
        dateCoursPropose = null;
        sourceCoursPropose = null;
    }

    public void setCoursAriary(String coursAriary) {
        this.coursAriary = Double.parseDouble(coursAriary);
    }
    public void setDateMiseAJour(String dateMiseAJour) {
        this.dateMiseAJour = LocalDateTime.parse(dateMiseAJour);
    }
}
