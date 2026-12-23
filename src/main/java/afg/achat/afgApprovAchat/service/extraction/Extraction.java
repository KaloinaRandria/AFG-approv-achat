package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.audit.TypeExtraction;

/**
 * Fichier prêt à être remis, avec ce qu'il faut pour le journal.
 *
 * @param reference numéro de la demande pour un dossier, sinon {@code null}
 * @param filtres   filtres en clair, {@code null} si aucun
 */
public record Extraction(TypeExtraction type, String reference, String filtres, int nbLignes,
                         String nomFichier, byte[] contenu) {
}
