package afg.achat.afgApprovAchat.service.securite;

import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/** Principe des quatre yeux : règle unique utilisée par le barème, les comptes, l'inventaire et le circuit des demandes. */
class HabilitationsTest {

    private static final Utilisateur MAKER = utilisateur(1);
    private static final Utilisateur SOUMETTEUR = utilisateur(2);
    private static final Utilisateur CHECKER = utilisateur(3);

    @Test
    void laMemePersonneSeCompareParIdentifiantEtJamaisAvecUnInconnu() {
        assertTrue(Habilitations.estLaMemePersonne(MAKER, utilisateur(1)));
        assertFalse(Habilitations.estLaMemePersonne(MAKER, CHECKER));
        assertFalse(Habilitations.estLaMemePersonne(MAKER, null));
        assertFalse(Habilitations.estLaMemePersonne(null, null));
    }

    @Test
    void estAuteurDeLUnQuelconqueDesAuteurs() {
        assertTrue(Habilitations.estAuteur(SOUMETTEUR, MAKER, SOUMETTEUR));
        assertFalse(Habilitations.estAuteur(CHECKER, MAKER, SOUMETTEUR));
        assertFalse(Habilitations.estAuteur(CHECKER, (Utilisateur[]) null));
        assertFalse(Habilitations.estAuteur(null, MAKER));
    }

    @Test
    void unAuteurNeValidePasSonPropreTravail() {
        Authentication checker = auth("ROLE_RH", "ROLE_CHECKER");
        assertFalse(Habilitations.peutValiderDemandeDe(checker, Habilitations.RH, MAKER, MAKER));
        assertFalse(Habilitations.respecteQuatreYeux(checker, SOUMETTEUR, MAKER, SOUMETTEUR));
        assertTrue(Habilitations.peutValiderDemandeDe(checker, Habilitations.RH, CHECKER, MAKER));
    }

    @Test
    void unAuteurInconnuNeBloquePas() {
        Authentication checker = auth("ROLE_RH", "ROLE_CHECKER");
        assertTrue(Habilitations.peutValiderDemandeDe(checker, Habilitations.RH, CHECKER, (Utilisateur) null));
        assertTrue(Habilitations.respecteQuatreYeux(checker, CHECKER, null, null));
    }

    @Test
    void leRoleDeValideurDuDomaineResteExige() {
        assertFalse(Habilitations.peutValiderDemandeDe(auth("ROLE_IT", "ROLE_CHECKER"), Habilitations.RH, CHECKER, MAKER));
        assertFalse(Habilitations.peutValiderDemandeDe(auth("ROLE_RH", "ROLE_MAKER"), Habilitations.RH, CHECKER, MAKER));
    }

    @Test
    void lAdministrateurPeutValiderSonPropreTravail() {
        Authentication admin = auth("ROLE_ADMIN");
        assertTrue(Habilitations.peutValiderDemandeDe(admin, Habilitations.RH, MAKER, MAKER));
        assertTrue(Habilitations.respecteQuatreYeux(admin, MAKER, MAKER, SOUMETTEUR));
    }

    private static Utilisateur utilisateur(int id) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        return u;
    }

    private static Authentication auth(String... roles) {
        return new UsernamePasswordAuthenticationToken("u", "p",
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }

    @Test
    void auditNeSeCumuleQuAvecUser() {
        assertDoesNotThrow(() -> Habilitations.verifierCumulAudit(roles("AUDIT")));
        assertDoesNotThrow(() -> Habilitations.verifierCumulAudit(roles("AUDIT", "USER")));
        // Sans AUDIT, aucun contrôle
        assertDoesNotThrow(() -> Habilitations.verifierCumulAudit(roles("IT", "CHECKER")));
        assertDoesNotThrow(() -> Habilitations.verifierCumulAudit(null));

        for (String r : new String[]{"ADMIN", "MAKER", "CHECKER", "MOYENS_GENERAUX", "FINANCE", "FINANCE_CONSULT", "SG"}) {
            var e = assertThrows(IllegalArgumentException.class,
                    () -> Habilitations.verifierCumulAudit(roles("AUDIT", "USER", r)), r);
            assertTrue(e.getMessage().contains(r));
        }
    }

    private static java.util.List<afg.achat.afgApprovAchat.model.utilisateur.Role> roles(String... noms) {
        return java.util.Arrays.stream(noms).map(n -> {
            var r = new afg.achat.afgApprovAchat.model.utilisateur.Role();
            r.setRole(n);
            return r;
        }).toList();
    }
}
