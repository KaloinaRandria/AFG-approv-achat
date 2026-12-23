package afg.achat.afgApprovAchat.service.audit;

import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.model.audit.JournalConnexion;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.audit.JournalConnexionRepo;
import afg.achat.afgApprovAchat.repository.utilisateur.UtilisateurRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** Journal des connexions à l'application. */
@Service
@RequiredArgsConstructor
public class JournalConnexionService {

    static final int TEXTE_MAX = 255;
    static final int IP_MAX = 64;

    private final JournalConnexionRepo journalRepo;
    private final UtilisateurRepo utilisateurRepo;

    /** Connexion ou déconnexion d'un compte connu. */
    @Transactional
    public void enregistrer(EvenementConnexion evenement, Utilisateur u, String adresseIp, String navigateur) {
        journalRepo.save(new JournalConnexion(null, LocalDateTime.now(), evenement, couper(u.getMail(), TEXTE_MAX),
                utilisateurRepo.getReferenceById(u.getId()), null, couper(adresseIp, IP_MAX), couper(navigateur, TEXTE_MAX)));
    }

    /** Échec : la saisie n'est gardée que si c'est une adresse, jamais un mot de passe tapé dans le mauvais champ. */
    @Transactional
    public void enregistrerEchec(String saisie, String motif, String adresseIp, String navigateur) {
        String identifiant = saisie == null ? "" : saisie.trim();
        Utilisateur compte = identifiant.isEmpty() ? null : utilisateurRepo.findByMail(identifiant);
        boolean adresse = compte != null || identifiant.matches("[^\\s@]+@[^\\s@]+\\.[A-Za-z]{2,}");
        journalRepo.save(new JournalConnexion(null, LocalDateTime.now(), EvenementConnexion.ECHEC,
                adresse ? couper(identifiant, TEXTE_MAX) : null, compte, couper(motif, TEXTE_MAX),
                couper(adresseIp, IP_MAX), couper(navigateur, TEXTE_MAX)));
    }

    @Transactional(readOnly = true)
    public Page<JournalConnexion> rechercher(EvenementConnexion evenement, String texte, Periode periode, Pageable pageable) {
        return journalRepo.rechercher(evenement, texte == null ? "" : texte.trim(), periode.debut(), periode.fin(), pageable);
    }

    private static String couper(String texte, int max) {
        return texte == null || texte.length() <= max ? texte : texte.substring(0, max);
    }
}
