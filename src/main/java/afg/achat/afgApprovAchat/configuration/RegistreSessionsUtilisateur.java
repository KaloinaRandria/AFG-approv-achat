package afg.achat.afgApprovAchat.configuration;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistryImpl;

import java.util.List;

/**
 * Registre des sessions ouvertes, rangées par identifiant d'utilisateur.
 *
 * <p>Chaque connexion recharge un nouvel objet {@link Utilisateur}, qui ne redéfinit pas
 * {@code equals} : avec le registre standard, deux connexions du même compte passent pour deux
 * personnes et {@code maximumSessions(1)} ne bloque rien.</p>
 */
public class RegistreSessionsUtilisateur extends SessionRegistryImpl {

    @Override
    public void registerNewSession(String sessionId, Object principal) {
        super.registerNewSession(sessionId, cle(principal));
    }

    @Override
    public List<SessionInformation> getAllSessions(Object principal, boolean includeExpiredSessions) {
        return super.getAllSessions(cle(principal), includeExpiredSessions);
    }

    /** Une clé déjà convertie est rendue telle quelle (changement d'identifiant de session). */
    private static Object cle(Object principal) {
        return principal instanceof Utilisateur u ? (Object) u.getId() : principal;
    }
}
