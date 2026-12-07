package afg.achat.afgApprovAchat.service.bonCommande;

import java.util.List;

/**
 * Données saisies dans le formulaire d'un bon de commande manuel.
 *
 * @param id          identifiant du bon à modifier ; vide pour une création
 * @param description titre du bon, imprimé au-dessus des lignes (ex. « BRANDING GAB AEROPORT IVATO »)
 * @param tauxRemise  remise en pourcentage du montant HT
 * @param tauxTVA     TVA en pourcentage du montant HT remisé
 * @param deviseId    devise des prix du bon ; vide = ariary
 */
public record SaisieBonCommande(String id,
                                String fournisseurId,
                                String referenceFournisseur,
                                String dateLivraisonPrevue,
                                String lieuLivraison,
                                String modalitePaiement,
                                String referenceApprobation,
                                String description,
                                Double tauxRemise,
                                Double tauxTVA,
                                List<Ligne> lignes,
                                String deviseId) {

    /** Saisie en ariary. */
    public SaisieBonCommande(String id, String fournisseurId, String referenceFournisseur,
                             String dateLivraisonPrevue, String lieuLivraison, String modalitePaiement,
                             String referenceApprobation, String description, Double tauxRemise,
                             Double tauxTVA, List<Ligne> lignes) {
        this(id, fournisseurId, referenceFournisseur, dateLivraisonPrevue, lieuLivraison, modalitePaiement,
                referenceApprobation, description, tauxRemise, tauxTVA, lignes, null);
    }

    /**
     * Une ligne du bon : désignation libre, quantité, unité et prix unitaire HT.
     *
     * @param codeArticle    article concerné, facultatif ; il n'est pas imprimé
     * @param demandeFilleId ligne de demande que cette ligne commande, facultative ;
     *                       elle fixe l'article ; la quantité au-delà de son reste à
     *                       commander est du réapprovisionnement de stock
     * @param resteAffiche   reste à commander de la ligne de demande affiché dans le formulaire : le
     *                       surplus n'est accepté que si ce reste n'a pas diminué entre-temps
     */
    public record Ligne(String designation,
                        String codeArticle,
                        String quantite,
                        String unite,
                        String prixUnitaire,
                        String demandeFilleId,
                        String resteAffiche) {

        /** Ligne sans reste affiché : elle ne peut pas dépasser le reste à commander. */
        public Ligne(String designation, String codeArticle, String quantite, String unite, String prixUnitaire,
                     String demandeFilleId) {
            this(designation, codeArticle, quantite, unite, prixUnitaire, demandeFilleId, null);
        }

        /** Ligne libre, sans lien avec une demande. */
        public Ligne(String designation, String codeArticle, String quantite, String unite, String prixUnitaire) {
            this(designation, codeArticle, quantite, unite, prixUnitaire, null, null);
        }

        /** Ligne laissée entièrement vide dans le formulaire. */
        public boolean estVide() {
            return vide(designation) && vide(codeArticle) && vide(quantite) && vide(prixUnitaire);
        }

        private static boolean vide(String s) {
            return s == null || s.isBlank();
        }
    }
}
