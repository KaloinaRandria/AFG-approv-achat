package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import afg.achat.afgApprovAchat.service.workflow.WorkflowException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CoursOfficielServiceTest {

    private static final LocalDate VENDREDI = LocalDate.of(2026, 12, 4);

    private final UtilisateurService utilisateurService = mock(UtilisateurService.class);
    private final EmailSenderService ess = mock(EmailSenderService.class);
    private final CoursOfficielService service = new CoursOfficielService(utilisateurService, ess, 1);

    @BeforeEach
    void setUp() {
        Utilisateur finance = mock(Utilisateur.class);
        when(finance.getMail()).thenReturn("finance@exemple.test");
        when(utilisateurService.getUtilisateursByRole("FINANCE")).thenReturn(List.of(finance));
    }

    private static Devise devise(String code, double cours, LocalDateTime validation) {
        Devise d = new Devise();
        d.setAcronyme(code);
        d.setCoursAriary(String.valueOf(cours));
        if (validation != null) d.setDateMiseAJour(validation.toString());
        return d;
    }

    @Test
    void leCoursDuVendrediVautEncoreLeLundiMaisPlusLeMardi() {
        Devise usd = devise("USD", 4400, VENDREDI.atTime(9, 0));
        assertTrue(service.estValide(usd, VENDREDI));
        assertTrue(service.estValide(usd, VENDREDI.plusDays(3)));
        assertFalse(service.estValide(usd, VENDREDI.plusDays(4)));
    }

    @Test
    void sansCoursOuSansValidationPasDeCoursOfficiel() {
        assertFalse(service.estValide(devise("USD", 0, LocalDateTime.now())));
        assertFalse(service.estValide(devise("USD", 4400, null)));
        assertTrue(service.estValide(devise("MGA", 1, null)));
        assertTrue(service.estValide(null));
    }

    @Test
    void uneSimplePropositionNeSuffitPas() {
        Devise usd = devise("USD", 0, null);
        usd.setCoursPropose(4400.0);
        assertFalse(service.estValide(usd));
    }

    @Test
    void figerCopieLeCoursValide() {
        DemandeMere demande = new DemandeMere();
        demande.setDevise(devise("USD", 4400, LocalDateTime.now()));
        service.figer(demande);
        assertEquals(4400.0, demande.getTauxChange());
        verifyNoInteractions(ess);
    }

    @Test
    void coursManquantBloqueEtPrevientLaFinanceUneFoisParJour() {
        DemandeMere demande = new DemandeMere();
        demande.setDevise(devise("USD", 0, null));
        assertThrows(WorkflowException.class, () -> service.figer(demande));
        assertThrows(WorkflowException.class, () -> service.exiger(demande));
        assertNull(demande.getTauxChange());
        verify(ess, times(1)).sendEmail(any());
    }
}
