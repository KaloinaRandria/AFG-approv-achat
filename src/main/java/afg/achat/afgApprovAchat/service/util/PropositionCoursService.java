package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.repository.util.DeviseRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Propose chaque matin un cours pour chaque devise, lu par {@link CoursIndicatifService}.
 * Une proposition n'est jamais utilisée par les documents tant que la Finance ne l'a pas validée.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PropositionCoursService {

    /**
     * @param proposees    devises dont le cours attend une validation
     * @param dejaValidees devises dont le cours a déjà été validé aujourd'hui (pas de proposition)
     * @param nonPubliees  devises que la source ne publie pas : cours à saisir
     */
    public record Resultat(List<String> proposees, List<String> dejaValidees, List<String> nonPubliees) {}

    private final DeviseRepo deviseRepo;
    private final CoursIndicatifService coursIndicatifService;

    /** Du lundi au vendredi à 7 h 30 par défaut ; {@code devise.cours-propose.cron=-} pour désactiver. */
    @Scheduled(cron = "${devise.cours-propose.cron:0 30 7 * * MON-FRI}", zone = "Indian/Antananarivo")
    public void proposerChaqueMatin() {
        try {
            log.info("Cours des devises proposés à la Finance : {}", proposer());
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
                r.dejaValidees().add(d.getAcronyme());
                continue;
            }
            try {
                CoursIndicatifService.CoursIndicatif c = coursIndicatifService.coursIndicatif(d.getAcronyme());
                deviseRepo.proposerCours(d.getId(), c.coursAriary(),
                        c.dateSource() != null ? c.dateSource() : LocalDateTime.now(), c.source());
                r.proposees().add(d.getAcronyme());
            } catch (IllegalArgumentException e) {
                r.nonPubliees().add(d.getAcronyme());
            }
        }
        return r;
    }
}
