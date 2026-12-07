package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.DocumentEnDevise;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import afg.achat.afgApprovAchat.service.workflow.WorkflowException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cours officiel d'une devise : celui que la Finance a validé, et seulement s'il est récent.
 *
 * <p>Un document en devise peut être saisi sans taux. Le taux est exigé, puis figé, quand le document
 * s'engage dans la suite du circuit : validation des Moyens Généraux (ou envoi au CODEP) pour une
 * demande, soumission pour un bon de commande.</p>
 */
@Slf4j
@Service
public class CoursOfficielService {

    private final UtilisateurService utilisateurService;
    private final EmailSenderService ess;
    private final int validiteJoursOuvres;

    /** Dernier jour où la Finance a été prévenue, par devise : un seul mail par jour et par devise. */
    private final Map<String, LocalDate> derniereAlerte = new ConcurrentHashMap<>();

    public CoursOfficielService(UtilisateurService utilisateurService, EmailSenderService ess,
                                @Value("${devise.cours.validite-jours-ouvres:1}") int validiteJoursOuvres) {
        this.utilisateurService = utilisateurService;
        this.ess = ess;
        this.validiteJoursOuvres = Math.max(0, validiteJoursOuvres);
    }

    public int getValiditeJoursOuvres() {
        return validiteJoursOuvres;
    }

    /** Le cours a été validé par la Finance et n'est pas périmé (l'ariary est toujours valable). */
    public boolean estValide(Devise devise) {
        return estValide(devise, LocalDate.now());
    }

    boolean estValide(Devise devise, LocalDate jour) {
        if (devise == null || devise.estReference()) return true;
        return devise.getCoursAriary() > 0 && devise.getDateMiseAJour() != null
                && joursOuvresEcoules(devise.getDateMiseAJour().toLocalDate(), jour) <= validiteJoursOuvres;
    }

    /** Jours ouvrés (lundi à vendredi, fériés non déduits) après {@code du}, jusqu'à {@code au} inclus. */
    static long joursOuvresEcoules(LocalDate du, LocalDate au) {
        if (!du.isBefore(au)) return 0;
        return du.plusDays(1).datesUntil(au.plusDays(1))
                .filter(d -> d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY)
                .count();
    }

    /**
     * Refuse de continuer si la devise du document n'a pas de cours officiel récent ; la Finance en
     * est prévenue par mail. Ne modifie pas le document.
     */
    public void exiger(DocumentEnDevise document) {
        Devise devise = document.getDevise();
        if (estValide(devise)) return;
        prevenirFinance(devise);
        throw new WorkflowException("Le cours " + devise.getAcronyme() + " doit d'abord être "
                + (devise.getCoursAriary() > 0 ? "mis à jour" : "défini")
                + " par la Finance. Elle en est prévenue : réessayez une fois le cours validé.");
    }

    /** Copie sur le document le cours officiel du moment ; sans effet sur un document en ariary. */
    public void figer(DocumentEnDevise document) {
        if (!document.isDeviseEtrangere()) return;
        exiger(document);
        document.appliquerDevise(document.getDevise(), LocalDateTime.now());
    }

    private void prevenirFinance(Devise devise) {
        LocalDate aujourdhui = LocalDate.now();
        if (aujourdhui.equals(derniereAlerte.put(devise.getAcronyme(), aujourdhui))) return;
        try {
            for (Utilisateur u : utilisateurService.getUtilisateursByRole("FINANCE")) {
                if (u.getMail() == null || u.getMail().isBlank()) continue;
                Map<String, Object> props = new HashMap<>();
                props.put("destinataire", u);
                props.put("devise", devise.getAcronyme());
                props.put("designation", devise.getDesignation());
                props.put("lien", ess.lien("/devise/devise-pages"));
                ess.sendEmail(new Mail("coursAValider", u.getMail(),
                        "[AFG/MADA] - Cours " + devise.getAcronyme() + " à valider", props));
            }
        } catch (Exception e) {
            derniereAlerte.remove(devise.getAcronyme());
            log.error("La Finance n'a pas pu être prévenue du cours {} à valider", devise.getAcronyme(), e);
        }
    }
}
