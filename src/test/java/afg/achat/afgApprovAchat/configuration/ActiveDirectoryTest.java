package afg.achat.afgApprovAchat.configuration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ActiveDirectoryTest {

    // Les refus ont lieu avant tout appel réseau : aucun annuaire n'est contacté.
    private final ActiveDirectory activeDirectory = new ActiveDirectory(null);

    @Test
    void unMotDePasseVideEstRefuse() throws Exception {
        assertFalse(activeDirectory.authentify("jean.dupont@afgbank.com", ""));
    }

    @Test
    void unMotDePasseAbsentEstRefuse() throws Exception {
        assertFalse(activeDirectory.authentify("jean.dupont@afgbank.com", null));
    }

    @Test
    void unIdentifiantVideEstRefuse() throws Exception {
        assertFalse(activeDirectory.authentify(" ", "secret"));
    }

    @Test
    void lesCaracteresSpeciauxDuFiltreSontEchappesSelonLaRfc4515() {
        assertEquals("\\2a\\29\\28objectClass=\\2a\\5c\\00",
                ActiveDirectory.escapeFilter("*)(objectClass=*\\\0"));
    }

    @Test
    void unIdentifiantOrdinaireEstInchange() {
        assertEquals("jean.dupont@afgbank.com", ActiveDirectory.escapeFilter("jean.dupont@afgbank.com"));
    }
}
