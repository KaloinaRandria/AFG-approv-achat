package afg.achat.afgApprovAchat.service.parametre;

import afg.achat.afgApprovAchat.model.parametre.ParametreApplication;
import afg.achat.afgApprovAchat.model.parametre.ParametreApplication.Code;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.parametre.ParametreApplicationRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ParametreApplicationServiceTest {

    @Mock ParametreApplicationRepo repo;
    @InjectMocks ParametreApplicationService service;

    @Test
    void piedDePageLuUneSeuleFoisPuisGardeEnMemoire() {
        when(repo.findById(Code.PIED_DE_PAGE_DOCUMENT)).thenReturn(Optional.of(
                new ParametreApplication(Code.PIED_DE_PAGE_DOCUMENT, "LIGNE 1\r\n\n  LIGNE 2  \n")));

        assertEquals(List.of("LIGNE 1", "LIGNE 2"), service.piedDePage());
        assertEquals(List.of("LIGNE 1", "LIGNE 2"), service.piedDePage());
        verify(repo, times(1)).findById(Code.PIED_DE_PAGE_DOCUMENT);
    }

    @Test
    void piedDePageVideSiLeParametreNExistePas() {
        when(repo.findById(Code.PIED_DE_PAGE_DOCUMENT)).thenReturn(Optional.empty());

        assertTrue(service.piedDePage().isEmpty());
    }

    @Test
    void enregistrementNettoieLesLignesTraceLAuteurEtRelitEnsuite() {
        ParametreApplication p = new ParametreApplication(Code.PIED_DE_PAGE_DOCUMENT, "ANCIEN");
        when(repo.findById(Code.PIED_DE_PAGE_DOCUMENT)).thenReturn(Optional.of(p));
        assertEquals(List.of("ANCIEN"), service.piedDePage());
        Utilisateur admin = new Utilisateur();

        service.enregistrerPiedDePage("  CAPITAL  \r\n\r\nSIEGE\n", admin);

        ArgumentCaptor<ParametreApplication> enregistre = ArgumentCaptor.forClass(ParametreApplication.class);
        verify(repo).save(enregistre.capture());
        assertEquals("CAPITAL\nSIEGE", enregistre.getValue().getValeur());
        assertSame(admin, enregistre.getValue().getModifiePar());
        assertNotNull(enregistre.getValue().getDateModification());
        assertEquals(List.of("CAPITAL", "SIEGE"), service.piedDePage()); // relu après l'enregistrement
    }

    @Test
    void piedDePageVideRefuse() {
        assertThrows(IllegalArgumentException.class, () -> service.enregistrerPiedDePage(" \n \n", new Utilisateur()));
        verify(repo, never()).save(any());
    }

    @Test
    void tropDeLignesOuLigneTropLongueRefusees() {
        String septLignes = String.join("\n", "1", "2", "3", "4", "5", "6", "7");
        assertThrows(IllegalArgumentException.class, () -> service.enregistrerPiedDePage(septLignes, new Utilisateur()));
        String longue = "X".repeat(ParametreApplicationService.LONGUEUR_LIGNE_MAX + 1);
        assertThrows(IllegalArgumentException.class, () -> service.enregistrerPiedDePage(longue, new Utilisateur()));
        verify(repo, never()).save(any());
    }
}
