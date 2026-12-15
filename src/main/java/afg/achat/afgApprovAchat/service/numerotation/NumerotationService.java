package afg.achat.afgApprovAchat.service.numerotation;

import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.model.bonCommande.CompteurBonCommande;
import afg.achat.afgApprovAchat.model.perdiem.CompteurOrdreMission;
import afg.achat.afgApprovAchat.repository.bonCommande.CompteurBonCommandeRepo;
import afg.achat.afgApprovAchat.repository.perdiem.CompteurOrdreMissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/**
 * Numéro de départ des bons de commande et des ordres de mission, pour l'année en cours : permet de
 * continuer une numérotation papier. Règle les compteurs annuels {@code compteur_bc} et
 * {@code compteur_ordre_mission} ; l'attribution des numéros reste dans {@code IdGenerator} et
 * {@code MissionWorkflowService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NumerotationService {

    static final int NUMERO_MAX = 999_999;

    private final CompteurBonCommandeRepo compteurBonCommandeRepo;
    private final CompteurOrdreMissionRepo compteurOrdreMissionRepo;
    private final MissionRepo missionRepo;

    /**
     * État d'une numérotation.
     *
     * @param prochain       prochain numéro attribué
     * @param minimum        plus petit numéro de départ accepté (après le dernier utilisé)
     * @param dernierUtilise plus grand numéro porté par un document de l'année, 0 si aucun
     * @param apercu         prochain numéro tel qu'il serait imprimé aujourd'hui
     */
    public record Etat(TypeNumerotation type, int annee, int prochain, int minimum, int dernierUtilise, String apercu) {}

    /** Numérotations que l'utilisateur peut régler ; toutes pour l'audit, en lecture seule. */
    @Transactional(readOnly = true)
    public List<Etat> etats(Authentication auth) {
        LocalDate aujourdhui = LocalDate.now();
        return Arrays.stream(TypeNumerotation.values())
                .filter(t -> t.peutParametrer(auth) || Habilitations.estAudit(auth))
                .map(t -> etat(t, aujourdhui))
                .toList();
    }

    /**
     * Fixe le prochain numéro de l'année en cours.
     *
     * @return le prochain numéro, tel qu'il serait imprimé aujourd'hui
     * @throws IllegalArgumentException numéro absent, invalide ou déjà dépassé par un document existant
     */
    @Transactional
    public String definirProchain(TypeNumerotation type, Integer prochain, Authentication auth) {
        if (!type.peutParametrer(auth)) {
            throw new AccessDeniedException("Numérotation non autorisée : " + type);
        }
        if (prochain == null || prochain < 1 || prochain > NUMERO_MAX) {
            throw new IllegalArgumentException("Le prochain numéro doit être un nombre entier entre 1 et " + NUMERO_MAX + ".");
        }
        LocalDate aujourdhui = LocalDate.now();
        int annee = aujourdhui.getYear();

        // Le compteur est verrouillé avant de lire les numéros utilisés : aucun n'est attribué entre-temps
        int ancien = switch (type) {
            case BON_COMMANDE -> {
                compteurBonCommandeRepo.creerSiAbsent(annee);
                CompteurBonCommande c = compteurBonCommandeRepo.verrouiller(annee).orElseThrow();
                verifierLibre(type, prochain, annee);
                int avant = c.getDernierNumero();
                c.setDernierNumero(prochain - 1);
                compteurBonCommandeRepo.save(c);
                yield avant;
            }
            case ORDRE_MISSION -> {
                compteurOrdreMissionRepo.creerSiAbsent(annee);
                CompteurOrdreMission c = compteurOrdreMissionRepo.verrouiller(annee).orElseThrow();
                verifierLibre(type, prochain, annee);
                int avant = c.getDernierNumero();
                c.setDernierNumero(prochain - 1);
                compteurOrdreMissionRepo.save(c);
                yield avant;
            }
        };
        log.info("Numérotation {} {} : prochain numéro {} -> {} par {}", type, annee, ancien + 1, prochain, auth.getName());
        return type.formater(prochain, aujourdhui);
    }

    private Etat etat(TypeNumerotation type, LocalDate date) {
        int annee = date.getYear();
        int dernier = switch (type) {
            case BON_COMMANDE -> compteurBonCommandeRepo.findById(annee).map(CompteurBonCommande::getDernierNumero).orElse(0);
            case ORDRE_MISSION -> compteurOrdreMissionRepo.findById(annee).map(CompteurOrdreMission::getDernierNumero).orElse(0);
        };
        int utilise = dernierUtilise(type, annee);
        return new Etat(type, annee, dernier + 1, utilise + 1, utilise, type.formater(dernier + 1, date));
    }

    private void verifierLibre(TypeNumerotation type, int prochain, int annee) {
        int utilise = dernierUtilise(type, annee);
        if (prochain <= utilise) {
            throw new IllegalArgumentException(type.getLibelle() + " : le numéro " + utilise + " est déjà utilisé en "
                    + annee + ". Le prochain numéro doit être au moins " + (utilise + 1) + ".");
        }
    }

    private int dernierUtilise(TypeNumerotation type, int annee) {
        return switch (type) {
            case BON_COMMANDE -> compteurBonCommandeRepo.plusGrandNumeroUtilise(annee);
            case ORDRE_MISSION -> missionRepo.plusGrandeSequenceOm(annee);
        };
    }
}
