package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mails du circuit des missions, envoyés après la validation de la transaction :
 * aux valideurs de l'étape suivante, au RH MAKER en cas de renvoi, au missionnaire et au RH MAKER
 * au refus et à l'émission de l'ordre de mission.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MissionNotificationService {

    private static final String SUJET = "[AFG Bank - Missions] - ";

    private final EmailSenderService emailSenderService;
    private final UtilisateurService utilisateurService;

    /**
     * Prévient ceux qui agissent à l'étape où se trouve la mission (validation, paiement, décompte),
     * hors missionnaire, auteur de la saisie et auteur du décompte. Rien pour PAYEE : le décompte se
     * saisit au retour de mission (liste « à traiter » du RH MAKER).
     */
    public void aValider(Mission m) {
        EtapeMission etape = m.getStatut();
        if (!etape.attendUneAction() || etape == EtapeMission.PAYEE) return;
        prevenirActeurs(m, etape.getRoleRequis(), etape.getActionAttendue() + " (" + etape.getValideur() + ")");
    }

    /** Mission annulée après le paiement de l'avance : la Finance enregistre le reversement. */
    public void reversementARegler(Mission m) {
        prevenirActeurs(m, MissionReglementService.FINANCE, "Reversement de l'avance à enregistrer (mission annulée)");
    }

    private void prevenirActeurs(Mission m, String role, String aFaire) {
        Map<String, Utilisateur> dest = new LinkedHashMap<>();
        for (Utilisateur u : utilisateurService.getUtilisateursByRole(role)) {
            if (!u.isActif() || Habilitations.estAuteur(u, m.getMissionnaire(), m.getSaisiPar(), m.getRegularisePar())) continue;
            ajouter(dest, u);
        }
        if (dest.isEmpty()) {
            log.warn("Mission {} : personne à prévenir ({}).", m.getId(), role);
            return;
        }
        envoyer(m, dest, SUJET + aFaire + " : " + resume(m), aFaire + ".", null, null);
    }

    /**
     * Prévient de la décision : renvoi → RH MAKER (auteur de la saisie ou du décompte) ; refus, émission,
     * paiement et annulation → RH MAKER et missionnaire.
     */
    public void decision(Mission m, ValidationMission v) {
        Map<String, Utilisateur> dest = new LinkedHashMap<>();
        ajouter(dest, m.getSaisiPar());
        String sujet;
        String message;
        switch (v.getDecision()) {
            case RENVOI -> {
                if (v.getEtape() == EtapeMission.REGULARISATION_DRH) {
                    dest.clear();
                    ajouter(dest, m.getRegularisePar() != null ? m.getRegularisePar() : m.getSaisiPar());
                    sujet = SUJET + "Décompte de retour renvoyé pour correction : " + resume(m);
                    message = "Le DRH vous renvoie le décompte de retour pour correction.";
                } else {
                    sujet = SUJET + "Mission renvoyée pour correction : " + resume(m);
                    message = "Le DRH vous renvoie la mission pour correction. Corrigez-la puis soumettez-la de nouveau.";
                }
            }
            case PAIEMENT -> {
                ajouter(dest, m.getMissionnaire());
                sujet = SUJET + "Paiement enregistré : " + resume(m);
                message = "La Finance a enregistré un paiement du per diem.";
            }
            case ANNULATION -> {
                ajouter(dest, m.getMissionnaire());
                sujet = SUJET + "Mission annulée : " + resume(m);
                message = "La mission (ordre de mission n° " + m.getNumeroOm() + ") a été annulée.";
            }
            case REFUS -> {
                ajouter(dest, m.getMissionnaire());
                sujet = SUJET + "Mission refusée : " + resume(m);
                message = "La mission a été refusée (" + v.getEtape().getValideur() + ").";
            }
            case APPROBATION -> {
                if (m.getStatut() != EtapeMission.EMISE) return;
                ajouter(dest, m.getMissionnaire());
                sujet = SUJET + "Ordre de mission n° " + m.getNumeroOm() + " émis : " + resume(m);
                message = "L'ordre de mission n° " + m.getNumeroOm() + " est émis : il peut être imprimé depuis la fiche.";
            }
            default -> {
                return;
            }
        }
        envoyer(m, dest, sujet, message, v.getCommentaire(), v.getActeur());
    }

    private void envoyer(Mission m, Map<String, Utilisateur> dest, String sujet, String message,
                         String commentaire, Utilisateur acteur) {
        List<Mail> mails = new ArrayList<>();
        for (Utilisateur u : dest.values()) {
            Map<String, Object> props = new HashMap<>();
            props.put("destinataire", u);
            props.put("message", message);
            props.put("mission", m);
            props.put("commentaire", commentaire);
            props.put("acteur", acteur);
            props.put("lien", emailSenderService.lien("/mission/" + m.getId()));
            mails.add(new Mail("missionCircuit", u.getMail(), sujet, props));
        }
        apresCommit(() -> mails.forEach(emailSenderService::sendEmail));
    }

    private static void ajouter(Map<String, Utilisateur> dest, Utilisateur u) {
        if (u != null && u.getMail() != null && !u.getMail().isBlank()) {
            dest.putIfAbsent(u.getMail().trim().toLowerCase(), u);
        }
    }

    private static String resume(Mission m) {
        return m.getMissionnaire().getNom() + " — " + m.getDestination();
    }

    private static void apresCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    r.run();
                }
            });
        } else {
            r.run();
        }
    }
}
