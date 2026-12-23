package afg.achat.afgApprovAchat.configuration;

import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.audit.JournalConnexionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Inscrit au journal les connexions, échecs et déconnexions signalés par Spring Security.
 * Un journal indisponible n'empêche pas de se connecter : l'erreur part dans les logs.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EcouteurConnexions {

    private final JournalConnexionService journal;

    @EventListener
    public void connexion(AuthenticationSuccessEvent e) {
        compte(EvenementConnexion.CONNEXION, e.getAuthentication());
    }

    @EventListener
    public void deconnexion(LogoutSuccessEvent e) {
        compte(EvenementConnexion.DECONNEXION, e.getAuthentication());
    }

    @EventListener
    public void echec(AbstractAuthenticationFailureEvent e) {
        Authentication a = e.getAuthentication();
        tracer(() -> journal.enregistrerEchec(a.getName(), e.getException().getMessage(), adresseIp(a), navigateur()));
    }

    private void compte(EvenementConnexion evenement, Authentication a) {
        if (a.getPrincipal() instanceof Utilisateur u) {
            tracer(() -> journal.enregistrer(evenement, u, adresseIp(a), navigateur()));
        }
    }

    private static void tracer(Runnable inscription) {
        try {
            inscription.run();
        } catch (RuntimeException ex) {
            log.error("Journal des connexions : événement non enregistré", ex);
        }
    }

    private static String adresseIp(Authentication a) {
        return a.getDetails() instanceof WebAuthenticationDetails d ? d.getRemoteAddress() : null;
    }

    private static String navigateur() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes r
                ? r.getRequest().getHeader("User-Agent") : null;
    }
}
