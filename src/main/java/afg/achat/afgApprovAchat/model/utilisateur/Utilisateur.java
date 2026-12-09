package afg.achat.afgApprovAchat.model.utilisateur;


import afg.achat.afgApprovAchat.model.Referentiel;
import afg.achat.afgApprovAchat.model.util.Service;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "utilisateur", schema = Referentiel.SCHEMA)
public class Utilisateur {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) @Column(name = "id_utilisateur")
    int id;
    // Identité, poste, direction, supérieur, photo et statut : gérés dans afg-rh (lecture seule ici)
    @Column(insertable = false, updatable = false)
    String nom;
    @Column(insertable = false, updatable = false)
    String prenom;
    @Column(insertable = false, updatable = false)
    String mail;
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "utilisateur_role",
            joinColumns = @JoinColumn(name = "id_utilisateur"),
            inverseJoinColumns = @JoinColumn(name = "id_role")
    )
    private Set<Role> roles = new HashSet<>();
    @ManyToOne @JoinColumn(name = "id_superieur", referencedColumnName = "id_utilisateur", nullable = true,
            insertable = false, updatable = false)
    Utilisateur superieurHierarchique;
    @Column(insertable = false, updatable = false)
    String contact;
    @ManyToOne @JoinColumn(name = "id_pdp", referencedColumnName = "id_pdp", nullable = true,
            insertable = false, updatable = false)
    Pdp pdp;
    @ManyToOne @JoinColumn(name = "id_poste", referencedColumnName = "id_poste", nullable = true,
            insertable = false, updatable = false)
    Poste poste;
    @ManyToOne @JoinColumn(name = "id_service", referencedColumnName = "id_service", nullable = true,
            insertable = false, updatable = false)
    Service service;
    @ManyToMany
    @JoinTable(
            name = "utilisateur_validateur", schema = Referentiel.SCHEMA,
            joinColumns = @JoinColumn(name = "id_utilisateur"),
            inverseJoinColumns = @JoinColumn(name = "id_validateur")
    )
    private Set<Utilisateur> validateurs = new HashSet<>();


    @ManyToMany(mappedBy = "validateurs")
    private Set<Utilisateur> utilisateursAValider = new HashSet<>();

    /**
     * Compte actif. Un collaborateur parti est désactivé (jamais supprimé) :
     * il ne peut plus se connecter ni recevoir de tâches, son historique reste intact.
     */
    @Column(name = "actif", nullable = false, columnDefinition = "boolean not null default true",
            insertable = false, updatable = false)
    private boolean actif = true;

    public Utilisateur(String nom, String prenom, String mail, Set<Role> roles, Utilisateur superieurHierarchique, String contact) {
        this.setNom(nom);
        this.setPrenom(prenom);
        this.setMail(mail);
        this.setRoles(roles);
        this.setSuperieurHierarchique(superieurHierarchique);
        this.setContact(contact);
    }

    @PrePersist
    @PreUpdate
    private void verifierSuperieur() {
        if (superieurHierarchique != null && this.id != 0
                && superieurHierarchique.getId() == this.id) {
            throw new IllegalStateException(
                    "Un utilisateur ne peut pas être son propre supérieur hiérarchique"
            );
        }
    }


}
