package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.repository.util.DeviseRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Met à jour chaque matin le cours officiel de chaque devise, lu par {@link CoursIndicatifService} :
 * le cours lu est appliqué sans validation et tracé dans l'historique (auteur « Mise à jour
 * automatique »). La Finance peut ensuite le corriger depuis l'écran Devises ; un cours qu'elle a
 * déjà saisi dans la journée n'est pas écrasé.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PropositionCoursService {

    /**
     * @param misesAJour   devises dont le cours officiel vient d'être mis à jour
     * @param dejaAJour    devises dont le cours a déjà été mis à jour aujourd'hui (non écrasé)
     * @param nonPubliees  devises que la source ne publie pas : cours à saisir
     */
    public record Resultat(List<String> misesAJour, List<String> dejaAJour, List<String> nonPubliees) {}

    private final DeviseRepo deviseRepo;
    private final CoursIndicatifService coursIndicatifService;
    private final DeviseService deviseService;

    /** Tous les jours à 7 h 30 par défaut ; {@code devise.cours-propose.cron=-} pour désactiver. */
    @Scheduled(cron = "${devise.cours-propose.cron:0 30 7 * * *}", zone = "Indian/Antananarivo")
    public void proposerChaqueMatin() {
        try {
            log.info("Cours des devises mis à jour automatiquement : {}", proposer());
        } catch (Exception e) {
            // La Finance peut relancer depuis l'écran Devises ou saisir les cours
            log.warn("Cours des devises non récupérés : {}", e.getMessage());
        }
    }

    /** @throws IllegalStateException si la source est injoignable ou répond mal */
    public Resultat proposer() {
        Resultat r = new Resultat(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (Devise d : deviseRepo.findAll()) {
            if (d.estReference()) continue;
            if (d.getDateMiseAJour() != null && d.getCoursAriary() > 0
                    && d.getDateMiseAJour().toLocalDate().equals(LocalDate.now())) {
                r.dejaAJour().add(d.getAcronyme());
                continue;
            }
            try {
                CoursIndicatifService.CoursIndicatif c = coursIndicatifService.coursIndicatif(d.getAcronyme());
                deviseService.appliquerCoursAutomatique(d.getId(), c.coursAriary(), c.source());
                r.misesAJour().add(d.getAcronyme());
            } catch (IllegalArgumentException e) {
                r.nonPubliees().add(d.getAcronyme());
            }
        }
        return r;
    }
}
