package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.audit.TypeExtraction;

/** Extraction refusée (trop de lignes, demande introuvable…) : message à afficher sur la page de la liste. */
public class ExtractionImpossibleException extends RuntimeException {

    private final TypeExtraction type;

    public ExtractionImpossibleException(TypeExtraction type, String message) {
        super(message);
        this.type = type;
    }

    public TypeExtraction getType() { return type; }
}
