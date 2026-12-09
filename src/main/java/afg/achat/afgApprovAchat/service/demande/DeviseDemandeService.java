package afg.achat.afgApprovAchat.service.demande;

import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeFille.TypeApprovisionnement;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.repository.demande.DemandeFilleRepo;
import afg.achat.afgApprovAchat.service.util.CoursOfficielService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Devise d'une demande, choisie par les Moyens Généraux à leur étape (ariary par défaut).
 *
 * <p>Changer de devise :</p>
 * <ul>
 *   <li>vide les prix des lignes à acheter : un proforma dans une autre devise se ressaisit,
 *       il ne se déduit pas d'un prix converti ;</li>
 *   <li>convertit les prix des lignes servies depuis le stock (valorisées en ariary) avec le
 *       taux de la nouvelle devise, pour que la demande garde un seul total cohérent ;</li>
 *   <li>copie le cours officiel de la devise sur la demande ; s'il n'y en a pas encore, la demande
 *       reste sans taux jusqu'à la validation des Moyens Généraux ({@link #figerCours}).</li>
 * </ul>
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DeviseDemandeService {

    private final DemandeFilleRepo demandeFilleRepo;
    private final DemandeMereService demandeMereService;
    private final CoursOfficielService coursOfficielService;

    /**
     * Change la devise de la demande (les droits, étape M.G., sont contrôlés par l'appelant).
     *
     * @return nombre de lignes à acheter dont le prix est à ressaisir
     */
    public int changerDevise(DemandeMere demande, Devise nouvelle) {
        if (demande.getStatut() != StatutDemande.VALIDATION_N1) {
            throw new IllegalArgumentException("La devise ne se choisit qu'à l'étape des Moyens Généraux.");
        }
        String codeNouveau = nouvelle == null || nouvelle.getAcronyme() == null
                ? Devise.CODE_REFERENCE : nouvelle.getAcronyme();
        if (codeNouveau.equalsIgnoreCase(demande.getCodeDevise())) {
            return 0;
        }

        List<DemandeFille> lignes = demandeFilleRepo.findDemandeFilleByDemandeMere(demande);
        // Les lignes servies depuis le stock sont valorisées en ariary : sans cours, pas de prix en devise
        if (nouvelle != null && !nouvelle.estReference() && nouvelle.getCoursAriary() <= 0
                && lignes.stream().anyMatch(DeviseDemandeService::servieDepuisLeStock)) {
            throw new IllegalArgumentException("La Finance doit d'abord définir le cours " + codeNouveau
                    + " : la demande a des articles servis depuis le stock, valorisés en ariary.");
        }

        // Sans taux connu, aucune ligne n'est servie depuis le stock : rien à convertir
        double ancienTaux = demande.isTauxConnu() ? demande.getTauxEffectif() : 0;
        demande.appliquerDevise(nouvelle, LocalDateTime.now());

        int aRessaisir = 0;
        for (DemandeFille ligne : lignes) {
            if (ligne.getStatut() == StatutDemande.REFUSE) continue;
            if (ligne.getTypeApprovisionnement() == TypeApprovisionnement.STOCK) {
                // Prix FIFO : ancienne devise -> ariary -> nouvelle devise
                if (ligne.getPrixUnitaire() != null) {
                    ligne.setPrixUnitaire(demande.depuisAriary(ligne.getPrixUnitaire() * ancienTaux));
                }
            } else {
                ligne.setPrixUnitaire(null);
                ligne.setMontantEstime(null);
                aRessaisir++;
            }
            demandeFilleRepo.save(ligne);
        }
        demandeMereService.recalculerTotal(demande);
        return aRessaisir;
    }

    /**
     * Fige sur la demande le cours officiel du moment. Les lignes servies depuis le stock gardent
     * leur valeur en ariary : leur prix en devise suit le nouveau taux. Le total est à recalculer.
     *
     * @throws afg.achat.afgApprovAchat.service.workflow.WorkflowException sans cours officiel récent
     */
    public void figerCours(DemandeMere demande) {
        if (!demande.isDeviseEtrangere()) return;
        double ancienTaux = demande.isTauxConnu() ? demande.getTauxEffectif() : 0;
        coursOfficielService.figer(demande);
        if (ancienTaux <= 0 || ancienTaux == demande.getTauxEffectif()) return;
        for (DemandeFille ligne : demandeFilleRepo.findDemandeFilleByDemandeMere(demande)) {
            if (!servieDepuisLeStock(ligne) || ligne.getPrixUnitaire() == null) continue;
            ligne.setPrixUnitaire(demande.depuisAriary(ligne.getPrixUnitaire() * ancienTaux));
            demandeFilleRepo.save(ligne);
        }
    }

    private static boolean servieDepuisLeStock(DemandeFille ligne) {
        return ligne.getStatut() != StatutDemande.REFUSE
                && ligne.getTypeApprovisionnement() == TypeApprovisionnement.STOCK;
    }
}
