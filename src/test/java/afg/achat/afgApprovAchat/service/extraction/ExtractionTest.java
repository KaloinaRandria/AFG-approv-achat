package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.controller.ExtractionController;
import afg.achat.afgApprovAchat.model.audit.TypeExtraction;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ExtractionTest {

    private record Element(String texte, Double montant, LocalDateTime date, Boolean oui) {
    }

    @Test
    void lesValeursGardentLeurTypeEtLeTexteNEstJamaisUneFormule() throws Exception {
        LocalDateTime date = LocalDateTime.of(2026, 12, 15, 10, 30);
        byte[] fichier = new ClasseurExcel().feuille("Données", List.of(
                new Colonne<Element>("Texte", Element::texte), new Colonne<>("Montant", Element::montant),
                new Colonne<>("Date", Element::date), new Colonne<>("Oui", Element::oui)),
                List.of(new Element("=1+1", 1234.5, date, true), new Element(null, null, null, null))).octets();
        try (var classeur = new XSSFWorkbook(new ByteArrayInputStream(fichier))) {
            var ligne = classeur.getSheet("Données").getRow(1);
            assertEquals(CellType.STRING, ligne.getCell(0).getCellType());
            assertEquals("=1+1", ligne.getCell(0).getStringCellValue());
            assertEquals(1234.5, ligne.getCell(1).getNumericCellValue());
            assertEquals(date, ligne.getCell(2).getLocalDateTimeCellValue());
            assertEquals("Oui", ligne.getCell(3).getStringCellValue());
            assertEquals(2, classeur.getSheet("Données").getLastRowNum());
        }
    }

    @Test
    void listeTropLongueRefuseePlutotQueTronquee() {
        var page = new PageImpl<>(List.of("a"), PageRequest.of(0, 1), ExtractionListeService.LIGNES_MAX + 1L);
        var e = assertThrows(ExtractionImpossibleException.class,
                () -> ExtractionListeService.tout(TypeExtraction.DEMANDES, page));
        assertTrue(e.getMessage().contains("10001"));
    }

    @Test
    void nomDePieceSansSeparateurDeDossier() {
        assertEquals(".._.._etc_passwd", DossierDemandeService.nomSur("../../etc/passwd"));
        assertEquals("a_b.pdf", DossierDemandeService.nomSur("a\\b.pdf"));
        assertEquals("sans-nom", DossierDemandeService.nomSur(" "));
    }

    @Test
    void filtresVidesOmis() {
        assertNull(new Filtres().avec("Nom", " ").avec("Statut", null).texte());
        assertEquals("Nom : X ; Du : 01/12/2026", new Filtres().avec("Nom", "X").avec("Du", "01/12/2026").texte());
    }

    @Test
    void sansTraceAuJournalPasDeFichier() {
        var listes = mock(ExtractionListeService.class);
        var journal = mock(JournalExtractionService.class);
        var extraction = new Extraction(TypeExtraction.FOURNISSEURS, null, null, 1, "f.xlsx", new byte[]{1});
        when(listes.fournisseurs(any(), any(), any(), any())).thenReturn(extraction);
        when(journal.enregistrer(any(), any())).thenThrow(new IllegalStateException("base indisponible"));
        var controleur = new ExtractionController(listes, mock(DossierDemandeService.class), journal);
        var auth = new TestingAuthenticationToken(new Utilisateur(), null, "ROLE_AUDIT");

        assertThrows(IllegalStateException.class, () -> controleur.fournisseurs(null, null, null, auth));

        Mockito.reset(journal);
        var reponse = controleur.fournisseurs(null, null, null, auth);
        verify(journal).enregistrer(Mockito.eq(extraction), any());
        assertArrayEquals(new byte[]{1}, reponse.getBody());
    }

    @Test
    void empreinteSha256() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                JournalExtractionService.empreinte("abc".getBytes()));
    }
}
