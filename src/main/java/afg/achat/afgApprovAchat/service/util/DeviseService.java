package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.DeviseHistorique;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.util.DeviseRepo;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class DeviseService {
    @Autowired
    DeviseRepo deviseRepo;
    @Autowired
    DeviseHistoriqueService deviseHistoriqueService;

    public Devise[] getAllDevises() {
        return deviseRepo.findAll().toArray(new Devise[0]);
    }

    public void insertDevise(Devise devise) {
        deviseRepo.save(devise);
    }

    public boolean existeAcronyme(String acronyme) {
        return deviseRepo.findByAcronymeIgnoreCase(acronyme).isPresent();
    }

    public Optional<Devise> getDeviseById(int id) {
        return deviseRepo.findById(id);
    }

    /** L'ariary (monnaie de référence) ; {@code null} s'il n'est pas dans la table des devises. */
    public Devise getDeviseReference() {
        return deviseRepo.findByAcronymeIgnoreCase(Devise.CODE_REFERENCE).orElse(null);
    }

    /**
     * Devise choisie dans un formulaire (identifiant) ; l'ariary si rien n'est choisi.
     *
     * @throws IllegalArgumentException si l'identifiant ne correspond à aucune devise
     */
    public Devise lireDevise(String deviseId) {
        if (deviseId == null || deviseId.isBlank()) return getDeviseReference();
        try {
            return deviseRepo.findById(Integer.parseInt(deviseId.trim()))
                    .orElseThrow(() -> new IllegalArgumentException("Devise introuvable."));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Devise invalide.");
        }
    }

    /** Nombre de cours proposés qui attendent la validation de la Finance. */
    public long compterPropositions() {
        return deviseRepo.countByCoursProposeIsNotNull();
    }

    /**
     * La Finance valide le cours proposé : il devient le cours officiel.
     *
     * @param coursVu cours affiché à l'utilisateur ; refusé si la proposition a changé depuis
     */
    @Transactional
    public Devise validerProposition(int idDevise, double coursVu) {
        Devise devise = charger(idDevise);
        Double propose = devise.getCoursPropose();
        if (propose == null) {
            throw new IllegalArgumentException("aucun cours " + devise.getAcronyme() + " n'est à valider.");
        }
        if (Double.compare(propose, coursVu) != 0) {
            throw new IllegalArgumentException("le cours " + devise.getAcronyme()
                    + " proposé a changé entre-temps : vérifiez-le avant de valider.");
        }
        return modifierDevise(idDevise, String.valueOf(propose));
    }

    /**
     * Enregistre le cours officiel, avec son auteur dans l'historique. Reconfirmer un cours
     * inchangé compte aussi : sa date de validation est renouvelée. La proposition en attente
     * est effacée.
     */
    @Transactional
    public Devise modifierDevise(int idDevise, String coursAriary) {
        Devise devise = charger(idDevise);
        if (devise.estReference()) {
            throw new IllegalArgumentException("le cours de l'ariary ne se modifie pas.");
        }
        Utilisateur user = (Utilisateur) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return enregistrerCours(devise, coursAriary, user.getNom() + " " + user.getPrenom());
    }

    /**
     * Mise à jour automatique du matin : le cours lu sur la source devient le cours officiel, sans
     * validation. L'historique garde la source comme auteur ; la Finance peut corriger le cours ensuite.
     */
    @Transactional
    public Devise appliquerCoursAutomatique(int idDevise, double cours, String source) {
        if (!(cours > 0)) {
            throw new IllegalArgumentException("cours lu invalide : " + cours);
        }
        Devise devise = charger(idDevise);
        if (devise.estReference()) {
            throw new IllegalArgumentException("le cours de l'ariary ne se modifie pas.");
        }
        return enregistrerCours(devise, String.valueOf(cours), auteurAutomatique(source));
    }

    /** « Mise à jour automatique (exchangerate-api.com) » : la source sans protocole ni « www. ». */
    static String auteurAutomatique(String source) {
        String hote = source == null ? "" : source.trim().replaceFirst("^https?://", "").replaceFirst("^www\\.", "")
                .replaceFirst("/.*$", "");
        return hote.isEmpty() ? AUTEUR_AUTOMATIQUE : AUTEUR_AUTOMATIQUE + " (" + hote + ")";
    }

    /** Auteur inscrit dans l'historique pour une mise à jour automatique du cours. */
    public static final String AUTEUR_AUTOMATIQUE = "Mise à jour automatique";

    private Devise enregistrerCours(Devise devise, String coursAriary, String auteur) {
        LocalDateTime maintenant = LocalDateTime.now();
        deviseHistoriqueService.saveDeviseHistorique(new DeviseHistorique(devise,
                String.valueOf(devise.getCoursAriary()), coursAriary, maintenant, auteur));
        devise.setCoursAriary(coursAriary);
        devise.setDateMiseAJour(maintenant.toString());
        devise.effacerProposition();
        return deviseRepo.save(devise);
    }

    private Devise charger(int idDevise) {
        return deviseRepo.findById(idDevise)
                .orElseThrow(() -> new IllegalArgumentException("devise introuvable."));
    }
}
