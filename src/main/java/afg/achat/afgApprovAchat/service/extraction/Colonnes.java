package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeFille;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonLivraison.BonLivraisonFille;
import afg.achat.afgApprovAchat.model.bonLivraison.BonLivraisonMere;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieFille;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.StatutDemande;

import java.util.List;

import static afg.achat.afgApprovAchat.service.extraction.Libelles.*;

/** Colonnes communes aux listes extraites et au dossier d'une demande. */
final class Colonnes {

    private Colonnes() {
    }

    static final List<Colonne<DemandeMere>> DEMANDES = List.of(
            new Colonne<>("N° demande", DemandeMere::getId),
            new Colonne<>("Date", DemandeMere::getDateDemande),
            new Colonne<>("Demandeur", d -> nom(d.getDemandeur())),
            new Colonne<>("Direction", d -> direction(d.getDemandeur())),
            new Colonne<>("Type", d -> si(d.getTypeDemandeEffectif(), t -> t.getLibelle())),
            new Colonne<>("Nature", DemandeMere::getNatureDemande),
            new Colonne<>("Priorité", DemandeMere::getPriorite),
            new Colonne<>("Motif", DemandeMere::getMotifEvoque),
            new Colonne<>("Description", DemandeMere::getDescription),
            new Colonne<>("Ligne budgétaire", d -> centre(d.getCentreBudgetaire())),
            new Colonne<>("Mode de traitement", d -> si(d.getModeTraitement(), m -> m.getLibelle())),
            new Colonne<>("Passée au CODEP", d -> Boolean.TRUE.equals(d.getViaCodep())),
            new Colonne<>("Statut", d -> statut(d)),
            new Colonne<>("Devise", DemandeMere::getCodeDevise),
            new Colonne<>("Taux de change", DemandeMere::getTauxChange),
            new Colonne<>("Total estimé", DemandeMere::getTotalEstime),
            new Colonne<>("Total estimé (Ar)", DemandeMere::getTotalEstimeAriary),
            new Colonne<>("Transmission finance", d -> transmission(d.getStatutTransmissionFinance())),
            new Colonne<>("Annulée le", DemandeMere::getDateAnnulation),
            new Colonne<>("Annulée par", d -> nom(d.getAnnulePar())),
            new Colonne<>("Motif d'annulation", DemandeMere::getMotifAnnulation));

    static final List<Colonne<DemandeFille>> LIGNES_DEMANDE = List.of(
            new Colonne<>("N° demande", l -> l.getDemandeMere().getId()),
            new Colonne<>("Code article", l -> si(l.getArticle(), a -> a.getCodeArticle())),
            new Colonne<>("Désignation", l -> si(l.getArticle(), a -> a.getDesignation())),
            new Colonne<>("Famille", l -> si(l.getArticle(), a -> si(a.getFamille(), f -> f.getDescription()))),
            new Colonne<>("Quantité", DemandeFille::getQuantite),
            new Colonne<>("Quantité sur stock", DemandeFille::getQuantiteStock),
            new Colonne<>("Quantité à acheter", DemandeFille::getQuantiteAchat),
            new Colonne<>("Prix unitaire stock", DemandeFille::getPrixUnitaireStock),
            new Colonne<>("Prix unitaire achat", DemandeFille::getPrixUnitaireAchat),
            new Colonne<>("Montant", DemandeFille::getMontantTotal),
            new Colonne<>("Refusée", l -> l.getStatut() == StatutDemande.REFUSE));

    static final List<Colonne<BonCommandeMere>> BONS_COMMANDE = List.of(
            new Colonne<>("Identifiant", BonCommandeMere::getId),
            new Colonne<>("N° bon", BonCommandeMere::getNumero),
            new Colonne<>("Date", BonCommandeMere::getDateCreation),
            new Colonne<>("Objet", BonCommandeMere::getDescription),
            new Colonne<>("Fournisseur", b -> si(b.getFournisseur(), f -> f.getNom())),
            new Colonne<>("Demande d'origine", b -> si(b.getDemandeMere(), d -> d.getId())),
            new Colonne<>("Statut", b -> statut(b.getStatut())),
            new Colonne<>("Réception", b -> si(b.getStatutReception(), s -> s.getLibelle())),
            new Colonne<>("Devise", BonCommandeMere::getCodeDevise),
            new Colonne<>("Taux de change", BonCommandeMere::getTauxChange),
            new Colonne<>("Montant HT", BonCommandeMere::getMontantHT),
            new Colonne<>("Taux TVA", BonCommandeMere::getTauxTVA),
            new Colonne<>("Remise", BonCommandeMere::getRemise),
            new Colonne<>("Montant TTC", BonCommandeMere::getMontantTTC),
            new Colonne<>("Montant TTC (Ar)", BonCommandeMere::getMontantTTCAriary),
            new Colonne<>("Créé par", b -> nom(b.getCreateur())),
            new Colonne<>("Soumis par", b -> nom(b.getSoumisPar())),
            new Colonne<>("Soumis le", BonCommandeMere::getDateSoumission),
            new Colonne<>("Validé M.G. par", b -> nom(b.getValideMgPar())),
            new Colonne<>("M.G. par intérim de", b -> nom(b.getValideMgPour())),
            new Colonne<>("Validé M.G. le", BonCommandeMere::getDateValidationMg),
            new Colonne<>("Validé S.G. par", b -> nom(b.getValideSgPar())),
            new Colonne<>("S.G. par intérim de", b -> nom(b.getValideSgPour())),
            new Colonne<>("Validé S.G. le", BonCommandeMere::getDateValidationSg),
            new Colonne<>("Rejeté par", b -> nom(b.getRejetePar())),
            new Colonne<>("Rejeté par intérim de", b -> nom(b.getRejetePour())),
            new Colonne<>("Motif du rejet", BonCommandeMere::getMotifRejet));

    static final List<Colonne<BonCommandeFille>> LIGNES_COMMANDE = List.of(
            new Colonne<>("Bon de commande", l -> l.getBonCommandeMere().getId()),
            new Colonne<>("N° bon", l -> l.getBonCommandeMere().getNumero()),
            new Colonne<>("Demande", l -> si(l.getDemandeFille(), d -> si(d.getDemandeMere(), m -> m.getId()))),
            new Colonne<>("Code article", l -> si(l.getArticle(), a -> a.getCodeArticle())),
            new Colonne<>("Désignation", BonCommandeFille::getDesignationAffichee),
            new Colonne<>("Unité", BonCommandeFille::getUniteAffichee),
            new Colonne<>("Quantité commandée", BonCommandeFille::getQuantiteCommandee),
            new Colonne<>("Quantité reçue", BonCommandeFille::getQuantiteRecue),
            new Colonne<>("Prix unitaire HT", BonCommandeFille::getPrixUnitaireHT),
            new Colonne<>("Montant HT", BonCommandeFille::getMontantHT),
            new Colonne<>("Montant TTC", BonCommandeFille::getMontantTTCNet));

    static final List<Colonne<BonLivraisonMere>> BONS_LIVRAISON = List.of(
            new Colonne<>("N° bon de livraison", BonLivraisonMere::getId),
            new Colonne<>("Date de réception", BonLivraisonMere::getDateReception),
            new Colonne<>("Description", BonLivraisonMere::getDescription),
            new Colonne<>("Fournisseur", b -> si(b.getFournisseur(), f -> f.getNom())),
            new Colonne<>("Bon de commande", b -> si(b.getBonCommandeMere(), c -> c.getId())),
            new Colonne<>("N° bon de commande", b -> si(b.getBonCommandeMere(), c -> c.getNumero())),
            new Colonne<>("N° facture", BonLivraisonMere::getIdFacture),
            new Colonne<>("Devise", b -> si(b.getDevise(), d -> d.getAcronyme())),
            new Colonne<>("Total", BonLivraisonMere::getTotalPrix),
            new Colonne<>("Total (Ar)", BonLivraisonMere::getTotalPrixAriary));

    static final List<Colonne<BonLivraisonFille>> LIGNES_LIVRAISON = List.of(
            new Colonne<>("N° bon de livraison", l -> l.getBonLivraisonMere().getId()),
            new Colonne<>("Code article", l -> si(l.getArticle(), a -> a.getCodeArticle())),
            new Colonne<>("Désignation", l -> l.getArticle() != null ? l.getArticle().getDesignation()
                    : si(l.getBonCommandeFille(), c -> c.getDesignationAffichee())),
            new Colonne<>("Quantité commandée", BonLivraisonFille::getQuantiteDemande),
            new Colonne<>("Quantité reçue", BonLivraisonFille::getQuantiteRecu),
            new Colonne<>("Prix unitaire", BonLivraisonFille::getPrixUnitaire));

    static final List<Colonne<BonSortieMere>> BONS_SORTIE = List.of(
            new Colonne<>("N° bon de sortie", BonSortieMere::getNumeroBs),
            new Colonne<>("Créé le", BonSortieMere::getDateCreation),
            new Colonne<>("Confirmé le", BonSortieMere::getDateConfirmation),
            new Colonne<>("Demande", b -> si(b.getDemandeMere(), d -> d.getId())),
            new Colonne<>("Demandeur", b -> si(b.getDemandeMere(), d -> nom(d.getDemandeur()))),
            new Colonne<>("Créé par", b -> nom(b.getCreePar())),
            new Colonne<>("Statut", b -> statut(b.getStatut())),
            new Colonne<>("Commentaire", BonSortieMere::getCommentaire),
            new Colonne<>("Annulé le", BonSortieMere::getDateAnnulation),
            new Colonne<>("Annulé par", b -> nom(b.getAnnulePar())),
            new Colonne<>("Motif d'annulation", BonSortieMere::getMotifAnnulation));

    static final List<Colonne<BonSortieFille>> LIGNES_SORTIE = List.of(
            new Colonne<>("N° bon de sortie", l -> l.getBonSortieMere().getNumeroBs()),
            new Colonne<>("Code article", l -> si(l.getArticle(), a -> a.getCodeArticle())),
            new Colonne<>("Désignation", l -> si(l.getArticle(), a -> a.getDesignation())),
            new Colonne<>("Quantité sortie", BonSortieFille::getQuantiteSortie),
            new Colonne<>("Prix unitaire", BonSortieFille::getPrixUnitaire),
            new Colonne<>("Montant", BonSortieFille::getMontantTotal));
}
