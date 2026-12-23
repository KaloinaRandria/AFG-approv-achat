package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.audit.TypeExtraction;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeFille;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonLivraison.BonLivraisonFille;
import afg.achat.afgApprovAchat.model.bonLivraison.BonLivraisonMere;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieFille;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.util.EtapeWorkflow;
import afg.achat.afgApprovAchat.model.util.HistoriqueFinanceDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonCommande.BonCommandeFilleRepo;
import afg.achat.afgApprovAchat.repository.bonLivraison.BonLivraisonFilleRepo;
import afg.achat.afgApprovAchat.repository.bonLivraison.BonLivraisonMereRepo;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieFilleRepo;
import afg.achat.afgApprovAchat.service.BonSortieService;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeService;
import afg.achat.afgApprovAchat.service.demande.CodepPieceJointeService;
import afg.achat.afgApprovAchat.service.demande.DemandeAutreService;
import afg.achat.afgApprovAchat.service.demande.DemandeFilleService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.demande.DemandePieceJointeService;
import afg.achat.afgApprovAchat.service.demande.ValidationDemandeService;
import afg.achat.afgApprovAchat.service.paiement.PaiementDirectService;
import afg.achat.afgApprovAchat.service.util.HistoriqueFinanceDemandeService;
import afg.achat.afgApprovAchat.service.workflow.WorkflowService;
import afg.achat.afgApprovAchat.upload.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static afg.achat.afgApprovAchat.service.extraction.Libelles.*;

/**
 * Dossier complet d'une demande, en ZIP : un classeur (demande, lignes, validations, commandes,
 * livraisons, sorties, paiement) et toutes les pièces jointes. Un fichier absent du serveur est
 * signalé dans le classeur, il n'empêche pas l'extraction.
 */
@Service
@RequiredArgsConstructor
public class DossierDemandeService {

    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final DemandeMereService demandeMereService;
    private final DemandeFilleService demandeFilleService;
    private final DemandeAutreService demandeAutreService;
    private final ValidationDemandeService validationDemandeService;
    private final HistoriqueFinanceDemandeService historiqueFinanceService;
    private final PaiementDirectService paiementDirectService;
    private final BonCommandeService bonCommandeService;
    private final BonCommandeFilleRepo bonCommandeFilleRepo;
    private final BonLivraisonMereRepo bonLivraisonMereRepo;
    private final BonLivraisonFilleRepo bonLivraisonFilleRepo;
    private final BonSortieService bonSortieService;
    private final BonSortieFilleRepo bonSortieFilleRepo;
    private final DemandePieceJointeService demandePieceJointeService;
    private final CodepPieceJointeService codepPieceJointeService;
    private final StorageService storageService;
    private final WorkflowService workflowService;

    /** Pièce jointe de la demande ou du CODEP. {@code dansArchive} : chemin dans le ZIP, null si introuvable. */
    private record Piece(String origine, String nom, String nomStocke, long taille, LocalDateTime date, String dansArchive) {
    }

    @Transactional(readOnly = true)
    public Extraction extraire(String id, Utilisateur auditeur, Authentication auth) {
        DemandeMere demande = demandeMereService.getDemandeMereById(id).orElseThrow(() ->
                new ExtractionImpossibleException(TypeExtraction.DOSSIER_DEMANDE, "Demande introuvable."));
        if (!workflowService.aAccesDemande(demande, auditeur, auth)) {
            throw new ExtractionImpossibleException(TypeExtraction.DOSSIER_DEMANDE, "Accès refusé à cette demande.");
        }

        LocalDateTime maintenant = LocalDateTime.now();
        ByteArrayOutputStream sortie = new ByteArrayOutputStream();
        List<Piece> pieces;
        try (ZipOutputStream zip = new ZipOutputStream(sortie)) {
            pieces = ajouterPieces(zip, demande);
            ajouter(zip, "dossier-" + demande.getId() + ".xlsx", classeur(demande, pieces, auditeur, maintenant));
        } catch (IOException e) {
            throw new UncheckedIOException("Création du dossier impossible", e);
        }
        return new Extraction(TypeExtraction.DOSSIER_DEMANDE, demande.getId(), null, pieces.size(),
                "audit-dossier-" + demande.getId() + "-" + maintenant.format(HORODATAGE) + ".zip", sortie.toByteArray());
    }

    private List<Piece> ajouterPieces(ZipOutputStream zip, DemandeMere demande) throws IOException {
        List<Piece> connues = new ArrayList<>();
        demandePieceJointeService.listByDemandeId(demande.getId()).forEach(p ->
                connues.add(new Piece("Demande", p.getOriginalName(), p.getStoredName(), p.getSize(), p.getUploadedAt(), null)));
        codepPieceJointeService.listByDemandeId(demande.getId()).forEach(p ->
                connues.add(new Piece("CODEP", p.getOriginalName(), p.getStoredName(), p.getSize(), p.getUploadedAt(), null)));

        List<Piece> pieces = new ArrayList<>();
        for (Piece p : connues) {
            Path fichier = p.nomStocke() == null ? null : storageService.load(p.nomStocke());
            String chemin = null;
            if (fichier != null && Files.isRegularFile(fichier)) {
                // Numéro devant le nom : deux pièces de même nom ne se remplacent pas
                chemin = "pieces-jointes/" + String.format("%02d", pieces.size() + 1) + "_" + nomSur(p.nom());
                ajouter(zip, chemin, Files.readAllBytes(fichier));
            }
            pieces.add(new Piece(p.origine(), p.nom(), p.nomStocke(), p.taille(), p.date(), chemin));
        }
        return pieces;
    }

    /** Nom sans caractère interdit ni séparateur de dossier. */
    static String nomSur(String nom) {
        return nom == null || nom.isBlank() ? "sans-nom" : nom.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
    }

    private static void ajouter(ZipOutputStream zip, String nom, byte[] contenu) throws IOException {
        zip.putNextEntry(new ZipEntry(nom));
        zip.write(contenu);
        zip.closeEntry();
    }

    private byte[] classeur(DemandeMere demande, List<Piece> pieces, Utilisateur auditeur, LocalDateTime maintenant) {
        List<DemandeFille> lignes = demandeFilleService.getDemandeFilleByDemandeMere(demande);
        List<BonCommandeMere> commandes = bonCommandeService.getBonsCommandeDeLaDemande(demande);
        List<BonLivraisonMere> livraisons = commandes.stream()
                .flatMap(bc -> bonLivraisonMereRepo.findByBonCommandeMereOrderByDateReceptionDesc(bc).stream()).toList();
        List<BonSortieMere> sorties = bonSortieService.getBonSortieByDemande(demande);
        List<BonCommandeFille> lignesCommande = commandes.isEmpty() ? List.of() : bonCommandeFilleRepo.lignesDesBons(commandes);
        List<BonLivraisonFille> lignesLivraison = livraisons.isEmpty() ? List.of() : bonLivraisonFilleRepo.lignesDesBons(livraisons);
        List<BonSortieFille> lignesSortie = sorties.isEmpty() ? List.of() : bonSortieFilleRepo.lignesDesBons(sorties);

        return new ClasseurExcel()
                .fiche("Demande", resume(demande, auditeur, maintenant))
                .feuille("Lignes", Colonnes.LIGNES_DEMANDE, lignes)
                .feuille("Validations", VALIDATIONS, validationDemandeService.getHistorique(demande))
                .feuille("Finance", FINANCE, historiqueFinanceService.getHistoriqueByDemande(demande))
                .feuille("Bons de commande", Colonnes.BONS_COMMANDE, commandes)
                .feuille("Lignes commandées", Colonnes.LIGNES_COMMANDE, lignesCommande)
                .feuille("Bons de livraison", Colonnes.BONS_LIVRAISON, livraisons)
                .feuille("Lignes livrées", Colonnes.LIGNES_LIVRAISON, lignesLivraison)
                .feuille("Bons de sortie", Colonnes.BONS_SORTIE, sorties)
                .feuille("Lignes sorties", Colonnes.LIGNES_SORTIE, lignesSortie)
                .feuille("Pièces jointes", PIECES, pieces)
                .octets();
    }

    private static final List<Colonne<ValidationDemande>> VALIDATIONS = List.of(
            new Colonne<>("Date", ValidationDemande::getDateAction),
            new Colonne<>("Étape", v -> si(v.getEtape(), e ->
                    EtapeWorkflow.libellesValidateur().getOrDefault(e, "Étape " + e))),
            new Colonne<>("Validateur", v -> nom(v.getValidateur())),
            new Colonne<>("Par intérim de", v -> v.getTitulaire() == null ? null : nom(v.getTitulaire())),
            new Colonne<>("Décision", v -> si(v.getDecision(), d -> switch (d) {
                case APPROUVE -> "Approuvée";
                case REFUSE -> "Refusée";
                case ANNULE -> "Annulée";
            })),
            new Colonne<>("Commentaire", ValidationDemande::getCommentaire));

    private static final List<Colonne<HistoriqueFinanceDemande>> FINANCE = List.of(
            new Colonne<>("Date", HistoriqueFinanceDemande::getDateAction),
            new Colonne<>("Action", h -> si(h.getActionFinance(), a -> switch (a) {
                case TRANSMISSION_FINANCE -> "Transmission à la finance";
                case PAIEMENT_EFFECTUE -> "Paiement effectué";
                case PAIEMENT_ANNULE -> "Paiement annulé";
                case ANNULATION_DEMANDEE -> "Annulation demandée";
                case ANNULATION_REFUSEE -> "Annulation refusée";
            })),
            new Colonne<>("Utilisateur", h -> nom(h.getUtilisateur())),
            new Colonne<>("Commentaire", HistoriqueFinanceDemande::getCommentaire));

    private static final List<Colonne<Piece>> PIECES = List.of(
            new Colonne<>("Origine", Piece::origine),
            new Colonne<>("Nom", Piece::nom),
            new Colonne<>("Taille (octets)", Piece::taille),
            new Colonne<>("Déposée le", Piece::date),
            new Colonne<>("Fichier dans l'archive", p -> p.dansArchive() == null ? "INTROUVABLE sur le serveur" : p.dansArchive()));

    private Map<String, Object> resume(DemandeMere demande, Utilisateur auditeur, LocalDateTime maintenant) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Colonne<DemandeMere> c : Colonnes.DEMANDES) m.put(c.titre(), c.valeur().apply(demande));
        demandeAutreService.getDetail(demande).ifPresent(d -> {
            m.put("Catégorie de dépense", si(d.getCategorie(), c -> c.getLibelle()));
            m.put("Bénéficiaire", d.getBeneficiaire());
            m.put("Montant de la dépense", d.getMontant());
        });
        paiementDirectService.getPaiementDirectParDemande(demande).ifPresent(p -> {
            m.put("Paiement : payé par", nom(p.getPayePar()));
            m.put("Paiement : payé le", p.getDatePaiement());
            m.put("Paiement : montant payé", p.getMontantPaye());
            m.put("Paiement : devise", p.getCodeDevise());
            m.put("Paiement : taux de change", p.getTauxChange());
            m.put("Paiement : montant payé (Ar)", p.getMontantPayeAriary());
            m.put("Paiement : commentaire", p.getCommentairePaiement());
        });
        m.put("Dossier extrait le", maintenant);
        m.put("Dossier extrait par", nom(auditeur));
        return m;
    }
}
