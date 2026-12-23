package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande.DecisionValidation;
import afg.achat.afgApprovAchat.model.util.EtapeWorkflow;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.util.TypeDemande;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etape;
import afg.achat.afgApprovAchat.service.workflow.FriseCircuit.Etat;

import java.util.ArrayList;
import java.util.List;

/**
 * Frise du circuit d'une demande d'achat ({@link FriseCircuit}) :
 *
 * <pre>
 * Création ─ N+1 ─ Moyens Généraux ─ [Comité de dépense] ─ Contrôleur de gestion ─ D.F.C. ─ S.G.
 * </pre>
 *
 * <p>Le circuit est celui d'{@link EtapeWorkflow#circuit(boolean, TypeDemande)} (raccourci selon le type) :
 * l'étape d'index {@code i > 0} est franchie par la décision prise au statut {@code circuit[i - 1]}.
 * Une étape faite porte le dernier valideur de ce statut dans l'historique, une étape refusée l'auteur du refus.
 * Une demande annulée l'a été après validation : toutes ses étapes sont faites.</p>
 */
public final class FriseDemande {

    private FriseDemande() {
    }

    public static List<Etape> construire(DemandeMere demande, List<ValidationDemande> historique,
                                         boolean viaCodep, TypeDemande type) {
        List<EtapeWorkflow> circuit = EtapeWorkflow.circuit(viaCodep, type);
        int nb = circuit.size();
        int statut = demande.getStatut();

        // Dernière approbation et dernier refus de chaque étape de la frise
        ValidationDemande[] approbation = new ValidationDemande[nb];
        ValidationDemande refus = null;
        int indexRefus = -1;
        for (ValidationDemande v : historique) {
            int i = indexFranchiPar(circuit, v.getEtape());
            if (i < 0) continue;
            if (v.getDecision() == DecisionValidation.APPROUVE) approbation[i] = v;
            if (v.getDecision() == DecisionValidation.REFUSE) {
                refus = v;
                indexRefus = i;
            }
        }

        int enCours;
        if (statut == StatutDemande.ANNULEE) {
            enCours = nb;                    // annulée après validation : circuit complet
        } else if (statut == StatutDemande.REFUSE) {
            enCours = -1;
            if (indexRefus < 0) indexRefus = 1;
        } else {
            enCours = EtapeWorkflow.numeroDansCircuit(statut, viaCodep, type);
        }

        List<Etape> frise = new ArrayList<>();
        for (int i = 0; i < nb; i++) {
            String libelle = i == 0 ? "Création" : circuit.get(i - 1).getLibelleValidateur();
            String icone = i == 0 ? "fa-pen" : circuit.get(i - 1).getIcone();
            String qui = i == 0 ? "Demandeur" : libelle;

            Etat etat;
            if (statut == StatutDemande.REFUSE) {
                etat = i < indexRefus ? Etat.FAIT : (i == indexRefus ? Etat.REFUSE : Etat.ABANDONNE);
            } else {
                etat = FriseCircuit.etatSelonPosition(i, enCours);
            }

            if (i == 0 && etat == Etat.FAIT) {
                frise.add(new Etape(libelle, qui, icone, etat, demande.getDemandeur(), demande.getDateDemande()));
                continue;
            }
            ValidationDemande v = etat == Etat.FAIT ? approbation[i] : (etat == Etat.REFUSE ? refus : null);
            frise.add(new Etape(libelle, qui, icone, etat,
                    v != null ? v.getValidateur() : null, v != null ? v.getDateAction() : null,
                    v != null ? v.getTitulaire() : null));
        }
        return frise;
    }

    /** Index de l'étape de la frise franchie par une décision prise au statut donné ; -1 si aucune. */
    static int indexFranchiPar(List<EtapeWorkflow> circuit, Integer statut) {
        if (statut == null) return -1;
        for (int i = 0; i < circuit.size() - 1; i++) {
            if (circuit.get(i).getStatut() == statut) return i + 1;
        }
        return -1;
    }
}
