package afg.achat.afgApprovAchat.service.util;

import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.util.DeviseRepo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Proposition quotidienne des cours, puis validation par la Finance. */
class PropositionCoursServiceTest {

    private final DeviseRepo repo = mock(DeviseRepo.class);
    private final CoursIndicatifService source = mock(CoursIndicatifService.class);
    private final PropositionCoursService propositions = new PropositionCoursService(repo, source);

    private static Devise devise(int id, String code, double cours, LocalDateTime validation) {
        Devise d = new Devise();
        d.setId(id);
        d.setAcronyme(code);
        d.setCoursAriary(String.valueOf(cours));
        if (validation != null) d.setDateMiseAJour(validation.toString());
        return d;
    }

    @AfterEach
    void nettoyer() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void proposeSansToucherAuCoursOfficiel() {
        Devise usd = devise(2, "USD", 4000, LocalDateTime.now().minusDays(3));
        when(repo.findAll()).thenReturn(List.of(devise(1, "MGA", 1, null), usd,
                devise(3, "EUR", 5000, LocalDateTime.now()), devise(4, "ZZZ", 0, null)));
        when(source.coursIndicatif("USD")).thenReturn(
                new CoursIndicatifService.CoursIndicatif("USD", 4400, null, "source"));
        when(source.coursIndicatif("ZZZ")).thenThrow(new IllegalArgumentException("non publiée"));

        PropositionCoursService.Resultat r = propositions.proposer();

        assertEquals(List.of("USD"), r.proposees());
        assertEquals(List.of("EUR"), r.dejaValidees());
        assertEquals(List.of("ZZZ"), r.nonPubliees());
        verify(repo).proposerCours(eq(2), eq(4400.0), any(), eq("source"));
        assertEquals(4000, usd.getCoursAriary());
    }

    @Test
    void sourceInjoignableNArretePasLaTacheDuMatin() {
        when(repo.findAll()).thenReturn(List.of(devise(2, "USD", 4000, null)));
        when(source.coursIndicatif("USD")).thenThrow(new IllegalStateException("injoignable"));
        assertDoesNotThrow(propositions::proposerChaqueMatin);
        verify(repo, never()).proposerCours(anyInt(), anyDouble(), any(), any());
    }

    @Test
    void laValidationRendLeCoursOfficielEtRefuseUnePropositionChangee() {
        DeviseService service = new DeviseService();
        service.deviseRepo = repo;
        service.deviseHistoriqueService = mock(DeviseHistoriqueService.class);
        Devise usd = devise(2, "USD", 4400, LocalDateTime.now().minusDays(3));
        usd.setCoursPropose(4400.0);
        when(repo.findById(2)).thenReturn(Optional.of(usd));
        when(repo.save(usd)).thenReturn(usd);
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken(mock(Utilisateur.class), null));

        assertThrows(IllegalArgumentException.class, () -> service.validerProposition(2, 4300));
        service.validerProposition(2, 4400);

        // Même valeur : la date de validation est renouvelée et l'auteur tracé
        assertEquals(LocalDateTime.now().toLocalDate(), usd.getDateMiseAJour().toLocalDate());
        assertNull(usd.getCoursPropose());
        verify(service.deviseHistoriqueService).saveDeviseHistorique(any());
    }
}
