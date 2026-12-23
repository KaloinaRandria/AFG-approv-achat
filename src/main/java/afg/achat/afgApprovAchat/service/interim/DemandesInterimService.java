package afg.achat.afgApprovAchat.service.interim;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande.DecisionValidation;
import afg.achat.afgApprovAchat.model.util.EtapeWorkflow;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.demande.DemandeMereSpec;
import afg.achat.afgApprovAchat.repository.demande.DemandeMereSpec.PerimetreInterim;
import afg.achat.afgApprovAchat.repository.demande.ValidationDemandeRepo;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Demandes d'achat qu'un intérimaire doit traiter à la place des titulaires qu'il remplace : liste,
 * tableau de bord et mail du premier jour. Le droit de décider est contrôlé demande par demande dans
 * {@code WorkflowService.calculerDroits} ; les deux suivent les mêmes règles.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DemandesInterimService {

    private final InterimService interimService;
    private final UtilisateurService utilisateurService;
    private final DemandeMereService demandeMereService;
    private final ValidationDemandeRepo validationDemandeRepo;

    /** Demandes à traiter par cette personne pour tous ses titulaires ; {@code null} si elle ne remplace personne. */
    public DemandeMereSpec.ParInterim aTraiterPar(Utilisateur current) {
        List<PerimetreInterim> perimetres = new ArrayList<>();
        interimService.titulairesRemplacesPar(current).forEach(t -> perimetres.add(perimetre(t)));
        List<Integer> suppleance = interimService.demandeursASuppleer(current);
        if (!suppleance.isEmpty()) {
            perimetres.add(new PerimetreInterim(null, Set.of(), Set.copyOf(suppleance)));
        }
        return criteres(current, perimetres);
    }

    /** Demandes qui attendent ce titulaire et que son intérimaire peut traiter, de la plus ancienne à la plus récente. */
    public Page<DemandeMere> enAttenteDe(Utilisateur titulaire, Utilisateur interimaire, int max) {
        return demandeMereService.search(DemandeMereSpec.SearchCriteria.builder()
                        .parInterim(criteres(interimaire, List.of(perimetre(titulaire)))).interimSeulement(true).build(),
                0, max, "dateDemande", "asc");
    }

    /** Toutes les demandes à traiter par intérim, de la plus ancienne à la plus récente. */
    public Page<DemandeMere> enAttentePour(Utilisateur current, int max) {
        DemandeMereSpec.ParInterim p = aTraiterPar(current);
        return p == null ? Page.empty() : demandeMereService.search(
                DemandeMereSpec.SearchCriteria.builder().parInterim(p).interimSeulement(true).build(),
                0, max, "dateDemande", "asc");
    }

    private DemandeMereSpec.ParInterim criteres(Utilisateur interimaire, List<PerimetreInterim> perimetres) {
        if (perimetres.isEmpty()) return null;
        return new DemandeMereSpec.ParInterim(interimaire.getId(), perimetres,
                validationDemandeRepo.demandesDejaDecideesPar(interimaire.getId(), DecisionValidation.APPROUVE,
                        StatutDemande.DECISION_CODEP));
    }

    /** Étapes tenues par les rôles du titulaire, et demandeurs dont il est le N+1 ou le validateur assigné. */
    private PerimetreInterim perimetre(Utilisateur titulaire) {
        Set<Integer> etapes = new HashSet<>();
        for (EtapeWorkflow e : EtapeWorkflow.values()) {
            if (e.getRoleValidateur() != null && Habilitations.compteARole(titulaire, e.getRoleValidateur())) {
                etapes.add(e.getStatut());
            }
        }
        Set<Integer> demandeurs = new HashSet<>(utilisateurService.getAllVisibleIds(titulaire.getId()));
        demandeurs.remove(titulaire.getId());
        return new PerimetreInterim(titulaire.getId(), etapes, demandeurs);
    }
}
