package afg.achat.afgApprovAchat.service.audit;

import afg.achat.afgApprovAchat.configuration.EcouteurConnexions;
import afg.achat.afgApprovAchat.model.audit.DomaineAudit;
import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.model.audit.JournalConnexion;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.audit.JournalConnexionRepo;
import afg.achat.afgApprovAchat.repository.utilisateur.UtilisateurRepo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Journal des connexions, piste d'audit et contrôles. */
class AuditTest {

    private final JournalConnexionRepo repo = mock(JournalConnexionRepo.class);
    private final UtilisateurRepo utilisateurs = mock(UtilisateurRepo.class);
    private final JournalConnexionService journal = new JournalConnexionService(repo, utilisateurs);

    private JournalConnexion echec(String saisie) {
        clearInvocations(repo);
        journal.enregistrerEchec(saisie, "motif", "10.0.0.1", "x".repeat(400));
        ArgumentCaptor<JournalConnexion> ligne = ArgumentCaptor.forClass(JournalConnexion.class);
        verify(repo).save(ligne.capture());
        return ligne.getValue();
    }

    @Test
    void unMotDePasseSaisiALaPlaceDeLAdresseNEstPasGarde() {
        assertNull(echec("MonSecret2026!").getIdentifiant());
        assertNull(echec("P@ssw0rd").getIdentifiant());
        assertNull(echec(null).getIdentifiant());
        assertEquals("inconnu@afgbank.mg", echec(" inconnu@afgbank.mg ").getIdentifiant());
        assertEquals(255, echec("a@b.mg").getNavigateur().length());
    }

    @Test
    void echecRattacheAuCompte() {
        Utilisateur u = new Utilisateur();
        when(utilisateurs.findByMail("soa@afgbank.mg")).thenReturn(u);
        JournalConnexion ligne = echec("soa@afgbank.mg");
        assertSame(u, ligne.getUtilisateur());
        assertEquals(EvenementConnexion.ECHEC, ligne.getEvenement());
    }

    /** Sans quoi une panne du journal fermerait l'application à tous. */
    @Test
    void unJournalEnPanneNEmpechePasLaConnexion() {
        when(repo.save(any())).thenThrow(new IllegalStateException("base indisponible"));
        var ecouteur = new EcouteurConnexions(journal);
        var jeton = new UsernamePasswordAuthenticationToken(new Utilisateur(), null, List.of());
        assertDoesNotThrow(() -> ecouteur.connexion(new AuthenticationSuccessEvent(jeton)));
        assertDoesNotThrow(() -> ecouteur.echec(new AuthenticationFailureBadCredentialsEvent(
                new UsernamePasswordAuthenticationToken("a@b.mg", "x"), new BadCredentialsException("refus"))));
        verify(repo, times(2)).save(any());
    }

    @Test
    void periodeJoursCompris() {
        Periode p = new Periode(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 15));
        assertEquals("2026-12-01T00:00", p.debut().toString());
        assertEquals("2026-12-16T00:00", p.fin().toString());
        assertNotNull(new Periode(null, null).debut());
    }

    @Test
    void liens() {
        assertEquals("/demande/fiche/DM00000012", DomaineAudit.DEMANDE.lien("DM00000012"));
        assertEquals("/fournisseur/list?nom=A%20%26%20B", DomaineAudit.FOURNISSEUR.lien("A & B"));
        assertEquals("/devise/devise-pages", DomaineAudit.DEVISE.lien(null));
        assertNull(DomaineAudit.DEMANDE.lien(null));
        assertNull(DomaineAudit.PARAMETRE.lien("X"));
    }

    /** Un domaine écrit dans le SQL mais absent de l'enum ferait échouer la page. */
    @Test
    void domainesDuSqlConnus() throws Exception {
        String vue = Files.readString(Path.of("scriptSQL/PROD/30_piste_audit_connexions.sql"));
        var domaines = Pattern.compile("^SELECT '[A-Z0-9]+-' \\|\\| .*?, '([A-Z_]+)'", Pattern.MULTILINE).matcher(vue);
        int n = 0;
        while (domaines.find()) {
            DomaineAudit.valueOf(domaines.group(1));
            n++;
        }
        assertEquals(22, n, "branches de v_piste_audit");
        for (ControleAudit c : ControleAudit.values()) {
            assertFalse(c.getRequete().contains("?"), c + " : « ? » réservé aux paramètres");
            assertTrue(c.getRequete().contains("AS date_constat"), c.name());
        }
    }
}
