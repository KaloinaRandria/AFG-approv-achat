package afg.achat.afgApprovAchat.service.parametre;

import afg.achat.afgApprovAchat.model.parametre.ParametreApplication;
import afg.achat.afgApprovAchat.model.parametre.ParametreApplication.Code;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.parametre.ParametreApplicationRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Paramètres de l'application modifiables par l'administrateur (écran Paramètres des documents).
 *
 * <p>Le pied de page des documents est lu à chaque page (GlobalModelAttribute) : il est gardé en
 * mémoire et relu en base seulement après une modification faite par cette application.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ParametreApplicationService {

    /** Nombre maximal de lignes du pied de page (il doit tenir en bas d'une page A4). */
    public static final int LIGNES_MAX = 6;

    /** Longueur maximale d'une ligne du pied de page. */
    public static final int LONGUEUR_LIGNE_MAX = 250;

    private final ParametreApplicationRepo repo;

    /** Pied de page en mémoire ({@code null} : à relire en base). */
    private volatile List<String> piedDePage;

    /** Lignes du pied de page des documents (liste vide si le paramètre n'existe pas). */
    public List<String> piedDePage() {
        List<String> lignes = piedDePage;
        if (lignes == null) {
            lignes = repo.findById(Code.PIED_DE_PAGE_DOCUMENT)
                    .map(p -> lignes(p.getValeur()))
                    .orElse(List.of());
            piedDePage = lignes;
        }
        return lignes;
    }

    /** Paramètre du pied de page, pour l'écran (date et auteur de la dernière modification). */
    public Optional<ParametreApplication> parametrePiedDePage() {
        return repo.findById(Code.PIED_DE_PAGE_DOCUMENT);
    }

    /**
     * Enregistre le pied de page : une ligne par ligne de texte, lignes vides ignorées.
     *
     * @throws IllegalArgumentException texte vide, trop de lignes ou ligne trop longue
     */
    @Transactional
    public void enregistrerPiedDePage(String texte, Utilisateur admin) {
        List<String> lignes = lignes(texte);
        if (lignes.isEmpty()) {
            throw new IllegalArgumentException("Le pied de page ne peut pas être vide.");
        }
        if (lignes.size() > LIGNES_MAX) {
            throw new IllegalArgumentException("Le pied de page compte au plus " + LIGNES_MAX + " lignes.");
        }
        for (String ligne : lignes) {
            if (ligne.length() > LONGUEUR_LIGNE_MAX) {
                throw new IllegalArgumentException("Une ligne du pied de page compte au plus "
                        + LONGUEUR_LIGNE_MAX + " caractères.");
            }
        }
        ParametreApplication p = repo.findById(Code.PIED_DE_PAGE_DOCUMENT)
                .orElseGet(() -> new ParametreApplication(Code.PIED_DE_PAGE_DOCUMENT, ""));
        p.setValeur(String.join("\n", lignes));
        p.setDateModification(LocalDateTime.now());
        p.setModifiePar(admin);
        repo.save(p);
        oublierApresValidation();
    }

    /** Vide le pied de page en mémoire une fois la modification validée en base (relu ensuite). */
    private void oublierApresValidation() {
        piedDePage = null;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    piedDePage = null;
                }
            });
        }
    }

    /** Lignes non vides d'un texte, sans espaces aux extrémités. */
    static List<String> lignes(String texte) {
        if (texte == null) return List.of();
        return Arrays.stream(texte.split("\\R"))
                .map(String::strip)
                .filter(l -> !l.isEmpty())
                .toList();
    }
}
