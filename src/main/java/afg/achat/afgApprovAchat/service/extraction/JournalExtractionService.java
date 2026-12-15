package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.audit.JournalExtraction;
import afg.achat.afgApprovAchat.model.audit.TypeExtraction;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.audit.JournalExtractionRepo;
import afg.achat.afgApprovAchat.repository.utilisateur.UtilisateurRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;

/** Journal des fichiers extraits par l'audit : chaque fichier est tracé avant d'être remis. */
@Service
@RequiredArgsConstructor
public class JournalExtractionService {

    private final JournalExtractionRepo journalRepo;
    private final UtilisateurRepo utilisateurRepo;

    @Transactional
    public JournalExtraction enregistrer(Extraction e, Utilisateur auteur) {
        return journalRepo.save(new JournalExtraction(null, LocalDateTime.now(),
                utilisateurRepo.getReferenceById(auteur.getId()), e.type(), e.reference(), e.filtres(),
                e.nbLignes(), e.nomFichier(), empreinte(e.contenu())));
    }

    @Transactional(readOnly = true)
    public Page<JournalExtraction> rechercher(TypeExtraction type, String auteur, Pageable pageable) {
        return journalRepo.rechercher(type, auteur == null ? "" : auteur.trim(), pageable);
    }

    static String empreinte(byte[] contenu) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenu));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 est fourni par toute JVM
        }
    }
}
