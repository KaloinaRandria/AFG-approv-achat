package afg.achat.afgApprovAchat.model.audit;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Subselect;

import java.time.LocalDateTime;

/** Une action de la piste d'audit : vue {@code v_piste_audit} (script 30), en lecture seule. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Immutable
// @Subselect : Hibernate ne compare pas la vue au schéma (ddl-auto=validate)
@Subselect("SELECT * FROM v_piste_audit")
public class PisteAudit {

    @Id
    @Column(name = "id_ligne")
    private String id;

    @Column(name = "date_action")
    private LocalDateTime date;

    @Enumerated(EnumType.STRING)
    @Column(name = "domaine")
    private DomaineAudit domaine;

    /** Numéro ou nom affiché. */
    @Column(name = "reference")
    private String reference;

    /** Identifiant de la fiche à ouvrir. */
    @Column(name = "cible")
    private String cible;

    @Column(name = "action")
    private String action;

    /** {@code null} quand l'historique d'origine n'enregistre pas l'auteur (livraisons). */
    @Column(name = "auteur")
    private String auteur;

    @Column(name = "detail")
    private String detail;

    public String getLien() {
        return domaine == null ? null : domaine.lien(cible);
    }
}
