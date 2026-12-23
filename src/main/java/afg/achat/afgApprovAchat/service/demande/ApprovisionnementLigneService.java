package afg.achat.afgApprovAchat.service.demande;

import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeFille.TypeApprovisionnement;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.PrixArticle;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieFilleRepo;
import afg.achat.afgApprovAchat.repository.demande.DemandeFilleRepo;
import afg.achat.afgApprovAchat.service.stock.LotStockService;
import afg.achat.afgApprovAchat.service.stock.ReservationStockService;
import afg.achat.afgApprovAchat.service.util.FormatNumber;
import afg.achat.afgApprovAchat.service.util.PrixArticleService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleSupplier;

import static afg.achat.afgApprovAchat.service.stock.ReservationStockService.TOLERANCE;

/**
 * Répartition d'une ligne de demande entre le stock et l'achat.
 *
 * <p>Les droits (Moyens Généraux, étape) sont contrôlés par l'appelant ; ce service garantit
 * la cohérence des données : tout ou rien, et pas de réservation au-delà du stock libre.</p>
 */
@Service
@Transactional
@RequiredArgsConstructor
public class ApprovisionnementLigneService {

    private final DemandeFilleRepo demandeFilleRepo;
    private final DemandeMereService demandeMereService;
    private final LotStockService lotStockService;
    private final ReservationStockService reservationStockService;
    private final BonSortieFilleRepo bonSortieFilleRepo;
    private final PrixArticleService prixArticleService;

    /**
     * Sert une partie (ou la totalité) d'une ligne à acheter depuis le stock.
     * Partie : la ligne garde la quantité à acheter et une ligne STOCK est créée pour le reste.
     * Totalité : la ligne passe en STOCK.
     *
     * @param prixRepli prix en ariary à utiliser si le prix FIFO ne peut pas être calculé
     * @return la ligne servie depuis le stock
     */
    public DemandeFille scinder(int ligneId, double qteStock, double prixRepli) {
        DemandeFille ligne = ligneModifiable(ligneId);
        verifierLigneAScinder(ligne, qteStock);

        String codeArticle = ligne.getArticle().getCodeArticle();
        double libre = reservationStockService.stockLibre(codeArticle, List.of(ligne.getId()));
        if (qteStock > libre + TOLERANCE) {
            throw new IllegalArgumentException("Stock insuffisant : " + FormatNumber.quantite(libre)
                    + " disponible(s), une fois déduit le stock réservé par les autres demandes.");
        }
        verifierTauxConnu(ligne.getDemandeMere());

        DemandeFille ligneStock = appliquerScission(ligne, qteStock, () -> prixRepli);
        demandeMereService.recalculerTotal(ligne.getDemandeMere());
        return ligneStock;
    }

    // ── Scission groupée (bouton « Répartir depuis le stock ») ───────────────

    /** Ligne ACHAT de la demande et ce que le stock libre peut en servir. */
    public record PropositionLigne(int ligneId, String codeArticle, String designation, double quantite,
                                   double stockLibre, double qteProposee, Double prixUnitaireStock) {}

    /** Proposition de répartition : le prix stock est {@code null} tant que le taux est inconnu. */
    public record Proposition(boolean tauxConnu, String codeDevise, List<PropositionLigne> lignes) {}

    /**
     * Propose, pour chaque ligne ACHAT de la demande, la quantité servable depuis le stock.
     * Par article, le stock libre est réparti entre les lignes dans l'ordre de saisie : deux
     * lignes du même article ne se voient pas proposer le même stock. Aucune écriture.
     */
    public Proposition proposer(DemandeMere demande) {
        Map<String, List<DemandeFille>> parArticle = lignesAchatParArticle(demande);
        List<PropositionLigne> lignes = new ArrayList<>();
        parArticle.forEach((codeArticle, lignesArticle) -> {
            double reste = reservationStockService.stockLibre(codeArticle, ids(lignesArticle));
            for (DemandeFille l : lignesArticle) {
                double qte = Math.max(0, Math.min(reste, l.getQuantite()));
                reste -= qte;
                Double prix = demande.isTauxConnu() && qte > 0
                        ? demande.depuisAriary(prixAriary(codeArticle, qte, () -> prixRepli(codeArticle)))
                        : null;
                lignes.add(new PropositionLigne(l.getId(), codeArticle, l.getArticle().getDesignation(),
                        l.getQuantite(), qte + Math.max(0, reste), qte, prix));
            }
        });
        lignes.sort(Comparator.comparingInt(PropositionLigne::ligneId));
        return new Proposition(demande.isTauxConnu(), demande.getCodeDevise(), lignes);
    }

    /**
     * Sert plusieurs lignes de la demande depuis le stock, en une transaction : tout ou rien.
     * Le stock libre est recalculé ici (il a pu changer depuis la proposition) et partagé, par
     * article, entre les lignes demandées. Si une ligne ne passe pas, rien n'est écrit et le
     * message liste toutes les lignes en cause.
     *
     * @param quantites quantité à servir depuis le stock, par identifiant de ligne (les quantités nulles sont ignorées)
     * @return les lignes servies depuis le stock
     */
    public List<DemandeFille> scinderLignes(DemandeMere demande, Map<Integer, Double> quantites) {
        Map<Integer, Double> aServir = new LinkedHashMap<>();
        quantites.forEach((id, q) -> { if (id != null && q != null && q > TOLERANCE) aServir.put(id, q); });
        if (aServir.isEmpty()) {
            throw new IllegalArgumentException("Aucune ligne à servir depuis le stock.");
        }
        verifierTauxConnu(demande);

        List<String> erreurs = new ArrayList<>();
        Map<String, List<DemandeFille>> parArticle = new LinkedHashMap<>();
        aServir.keySet().stream().sorted().forEach(id -> {
            DemandeFille ligne;
            try {
                ligne = ligneModifiable(id);
                if (ligne.getDemandeMere() == null || !Objects.equals(ligne.getDemandeMere().getId(), demande.getId())) {
                    throw new IllegalArgumentException("Ligne " + id + " : elle n'appartient pas à cette demande.");
                }
                verifierLigneAScinder(ligne, aServir.get(id));
            } catch (IllegalArgumentException e) {
                erreurs.add(e.getMessage());
                return;
            }
            parArticle.computeIfAbsent(ligne.getArticle().getCodeArticle(), k -> new ArrayList<>()).add(ligne);
        });

        // Stock libre lu une fois par article, avant toute écriture, puis décompté localement
        parArticle.forEach((codeArticle, lignesArticle) -> {
            double libre = reservationStockService.stockLibre(codeArticle, ids(lignesArticle));
            double qteDemandee = lignesArticle.stream().mapToDouble(l -> aServir.get(l.getId())).sum();
            if (qteDemandee > libre + TOLERANCE) {
                erreurs.add(codeArticle + " : " + FormatNumber.quantite(qteDemandee) + " demandé(s) depuis le stock, "
                        + FormatNumber.quantite(libre) + " disponible(s).");
            }
        });
        if (!erreurs.isEmpty()) {
            throw new IllegalArgumentException(String.join(" ; ", erreurs));
        }

        List<DemandeFille> servies = new ArrayList<>();
        parArticle.forEach((codeArticle, lignesArticle) -> {
            for (DemandeFille l : lignesArticle) {
                servies.add(appliquerScission(l, aServir.get(l.getId()), () -> prixRepli(codeArticle)));
            }
        });
        demandeMereService.recalculerTotal(demande);
        return servies;
    }

    // ── Cœur commun ──────────────────────────────────────────────────────────

    private static void verifierLigneAScinder(DemandeFille ligne, double qteStock) {
        if (ligne.getTypeApprovisionnement() == TypeApprovisionnement.STOCK) {
            throw new IllegalArgumentException(ligne.getArticle().getCodeArticle()
                    + " : cette ligne est déjà servie depuis le stock.");
        }
        double qteTotale = ligne.getQuantite();
        if (qteStock <= 0 || qteStock > qteTotale + TOLERANCE) {
            throw new IllegalArgumentException("Quantité stock invalide pour " + ligne.getArticle().getCodeArticle()
                    + " : entre 0 et " + FormatNumber.quantite(qteTotale) + ".");
        }
    }

    private static void verifierTauxConnu(DemandeMere demande) {
        if (!demande.isTauxConnu()) {
            throw new IllegalArgumentException("La Finance doit d'abord définir le cours "
                    + demande.getCodeDevise() + " : le stock est valorisé en ariary.");
        }
    }

    /**
     * Écrit la scission d'une ligne déjà contrôlée (quantité, stock libre, taux), sans recalculer
     * le total de la demande. Partie : la ligne garde l'achat et une ligne STOCK est créée ;
     * totalité : la ligne passe en STOCK.
     */
    private DemandeFille appliquerScission(DemandeFille ligne, double qteStock, DoubleSupplier prixRepli) {
        double qteTotale = ligne.getQuantite();
        double prix = ligne.getDemandeMere().depuisAriary(
                prixAriary(ligne.getArticle().getCodeArticle(), qteStock, prixRepli));

        if (Math.abs(qteTotale - qteStock) <= TOLERANCE) {
            ligne.setTypeApprovisionnement(TypeApprovisionnement.STOCK);
            ligne.setPrixUnitaire(prix);
            return demandeFilleRepo.save(ligne);
        }

        ligne.setQuantite(String.valueOf(qteTotale - qteStock));
        ligne.setTypeApprovisionnement(TypeApprovisionnement.ACHAT);
        ligne.setPrixUnitaire(ligne.getPrixUnitaire()); // recalcule le montant estimé
        demandeFilleRepo.save(ligne);

        DemandeFille ligneStock = new DemandeFille();
        ligneStock.setDemandeMere(ligne.getDemandeMere());
        ligneStock.setArticle(ligne.getArticle());
        ligneStock.setQuantite(String.valueOf(qteStock));
        ligneStock.setPrixUnitaire(prix);
        ligneStock.setStatut(ligne.getStatut());
        ligneStock.setTypeApprovisionnement(TypeApprovisionnement.STOCK);
        return demandeFilleRepo.save(ligneStock);
    }

    /** Prix FIFO en ariary, ou le prix de repli s'il ne peut pas être calculé. */
    private double prixAriary(String codeArticle, double qte, DoubleSupplier prixRepli) {
        try {
            return lotStockService.getPrixFifo(codeArticle, qte);
        } catch (RuntimeException e) {
            return prixRepli.getAsDouble();
        }
    }

    /** Dernier prix connu de l'article (repli du prix FIFO), 0 s'il n'y en a pas. */
    private double prixRepli(String codeArticle) {
        return prixArticleService.getDernierPrixByArticle(codeArticle)
                .map(PrixArticle::getPrixUnitaire)
                .orElse(0.0);
    }

    /** Lignes ACHAT non refusées de la demande, par article, dans l'ordre de saisie. */
    private Map<String, List<DemandeFille>> lignesAchatParArticle(DemandeMere demande) {
        Map<String, List<DemandeFille>> parArticle = new LinkedHashMap<>();
        demandeFilleRepo.findDemandeFilleByDemandeMere(demande).stream()
                .filter(l -> l.getStatut() != StatutDemande.REFUSE)
                .filter(l -> l.getTypeApprovisionnement() != TypeApprovisionnement.STOCK)
                .filter(l -> l.getArticle() != null)
                .sorted(Comparator.comparingInt(DemandeFille::getId))
                .forEach(l -> parArticle.computeIfAbsent(l.getArticle().getCodeArticle(), k -> new ArrayList<>()).add(l));
        return parArticle;
    }

    private static List<Integer> ids(List<DemandeFille> lignes) {
        return lignes.stream().map(DemandeFille::getId).toList();
    }

    /**
     * Remet une ligne servie depuis le stock à l'achat : elle libère sa réservation et sa
     * quantité non encore sortie apparaît dans les lignes à acheter (demande validée).
     * Sert quand le stock promis n'est plus là.
     */
    public DemandeFille remettreEnAchat(int ligneId) {
        DemandeFille ligne = ligneModifiable(ligneId);
        if (ligne.getTypeApprovisionnement() != TypeApprovisionnement.STOCK) {
            throw new IllegalArgumentException("Cette ligne n'est pas servie depuis le stock.");
        }

        double reste = ligne.getQuantite() - bonSortieFilleRepo.sumQuantiteSortieByDemandeFille(ligne);
        if (reste <= TOLERANCE) {
            throw new IllegalArgumentException("Cette ligne est déjà entièrement sortie du stock.");
        }

        ligne.setTypeApprovisionnement(TypeApprovisionnement.ACHAT);
        return demandeFilleRepo.save(ligne);
    }

    private DemandeFille ligneModifiable(int ligneId) {
        DemandeFille ligne = demandeFilleRepo.findById(ligneId)
                .orElseThrow(() -> new IllegalArgumentException("Ligne introuvable."));
        DemandeMere demande = ligne.getDemandeMere();
        if (ligne.getStatut() == StatutDemande.REFUSE || demande == null
                || demande.getStatut() == StatutDemande.REFUSE || demande.getStatut() == StatutDemande.ANNULEE) {
            throw new IllegalArgumentException("Ligne refusée, ou demande refusée ou annulée : rien à modifier.");
        }
        return ligne;
    }
}
