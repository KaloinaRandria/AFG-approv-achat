package afg.achat.afgApprovAchat.model.utilisateur;

import afg.achat.afgApprovAchat.model.Referentiel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * Photo d'un utilisateur ({@code referentiel.pdp}) : miniature recopiée par afg-rh, qui gère les
 * photos (décision D7, script 18_referentiel_matricule_photo.sql). Lecture seule ici : le login
 * achat n'a plus que SELECT sur cette table.
 */
@Entity
@Immutable
@Table(name = "pdp", schema = Referentiel.SCHEMA)
public class Pdp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY) @Column(name = "id_pdp")
    private Integer id;
    @Column(columnDefinition = "TEXT")
    private String thumbnail;
    private String original;
    public Pdp(String thumbnail, String original) {
        super();
        this.thumbnail = thumbnail;
        this.original = original;
    }
    public Pdp() {
        super();
    }
    public Integer getId() {
        return id;
    }
    public void setId(Integer id) {
        this.id = id;
    }
    public String getThumbnail() {
        return thumbnail;
    }
    public void setThumbnail(String thumbnail) {
        this.thumbnail = thumbnail;
    }
    public String getOriginal() {
        return original;
    }
    public void setOriginal(String original) {
        this.original = original;
    }

}
