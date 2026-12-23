package afg.achat.afgApprovAchat.service.demande;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.demande.ValidationDemandeRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class ValidationDemandeService {

    @Autowired
    private ValidationDemandeRepo validationDemandeRepo;

    public void logAction(ValidationDemande v) {
        validationDemandeRepo.save(v);
    }

    // titulaire : personne remplacée par l'auteur (intérim) ; null = il agit en son nom

    public void logValidation(DemandeMere demande, Utilisateur user, Utilisateur titulaire,
                              String commentaire, int etape) {
        enregistrer(demande, user, titulaire, etape, ValidationDemande.DecisionValidation.APPROUVE, commentaire);
    }

    /** Trace une action (modification, ajout de PJ…) sans changement de statut. */
    public void journaliser(DemandeMere demande, Utilisateur auteur, Utilisateur titulaire, int etape, String commentaire) {
        enregistrer(demande, auteur, titulaire, etape, ValidationDemande.DecisionValidation.APPROUVE, commentaire);
    }

    public void logRefus(DemandeMere demande, Utilisateur auteur, Utilisateur titulaire, String commentaire, int etape) {
        enregistrer(demande, auteur, titulaire, etape, ValidationDemande.DecisionValidation.REFUSE, commentaire);
    }

    /** Annulation d'une demande validée : étape propre, pour ne pas fausser les délais du circuit. */
    public void logAnnulation(DemandeMere demande, Utilisateur auteur, String motif) {
        enregistrer(demande, auteur, null, StatutDemande.ANNULEE, ValidationDemande.DecisionValidation.ANNULE, motif);
    }

    /** Une seule entrée d'historique pour un lot de pièces jointes ; rien si la liste est vide. */
    public void journaliserPiecesJointes(DemandeMere demande, Utilisateur auteur, Utilisateur titulaire, int etape,
                                         List<String> noms, String qualificatif) {
        if (noms == null || noms.isEmpty()) return;
        String liste = noms.stream().map(n -> "• " + n).collect(Collectors.joining("\n"));
        String type = (qualificatif == null || qualificatif.isBlank()) ? "" : qualificatif + " ";
        journaliser(demande, auteur, titulaire, etape,
                noms.size() + " pièce(s) jointe(s) " + type + "ajoutée(s) :\n" + liste);
    }

    private void enregistrer(DemandeMere demande, Utilisateur auteur, Utilisateur titulaire, int etape,
                             ValidationDemande.DecisionValidation decision, String commentaire) {
        ValidationDemande h = new ValidationDemande();
        h.setDemandeMere(demande);
        h.setValidateur(auteur);
        h.setTitulaire(titulaire);
        h.setEtape(etape);
        h.setDecision(decision);
        h.setCommentaire(commentaire);
        h.setDateAction(String.valueOf(LocalDateTime.now()));
        logAction(h);
    }

    public List<ValidationDemande> getHistorique(DemandeMere demande) {
        return validationDemandeRepo
                .findByDemandeMereOrderByDateActionAsc(demande);
    }
}
