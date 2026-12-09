package afg.achat.afgApprovAchat.configuration;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.session.SessionIdChangedEvent;
import org.springframework.security.web.authentication.session.ConcurrentSessionControlAuthenticationStrategy;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Une seule session par compte, alors que chaque connexion recharge un nouvel objet Utilisateur. */
class RegistreSessionsUtilisateurTest {

    private final RegistreSessionsUtilisateur registre = new RegistreSessionsUtilisateur();

    @Test
    void uneNouvelleConnexionDuMemeCompteFermeLaPrecedente() {
        registre.registerNewSession("navigateur1", utilisateur(1));

        connecter(utilisateur(1));

        assertTrue(registre.getSessionInformation("navigateur1").isExpired());
    }

    @Test
    void laConnexionDUnAutreCompteNeFermeRien() {
        registre.registerNewSession("navigateur1", utilisateur(1));

        connecter(utilisateur(2));

        assertFalse(registre.getSessionInformation("navigateur1").isExpired());
    }

    @Test
    void leChangementDIdentifiantDeSessionGardeLeCompte() {
        registre.registerNewSession("avant", utilisateur(1));

        registre.onApplicationEvent(new SessionIdChangedEvent(this) {
            @Override public String getOldSessionId() { return "avant"; }
            @Override public String getNewSessionId() { return "apres"; }
        });

        assertEquals(1, registre.getAllSessions(utilisateur(1), false).size());
        assertNull(registre.getSessionInformation("avant"));
    }

    /** Contrôle fait par Spring Security à la connexion, avec maximumSessions(1). */
    private void connecter(Utilisateur u) {
        new ConcurrentSessionControlAuthenticationStrategy(registre).onAuthentication(
                new UsernamePasswordAuthenticationToken(u, null, List.of()),
                new MockHttpServletRequest(), new MockHttpServletResponse());
    }

    private static Utilisateur utilisateur(int id) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        return u;
    }
}
