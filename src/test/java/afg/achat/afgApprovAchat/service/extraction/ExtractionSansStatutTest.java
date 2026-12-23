package afg.achat.afgApprovAchat.service.extraction;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.paiement.PaiementDirect;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieFilleRepo;
import afg.achat.afgApprovAchat.repository.paiement.PaiementDirectRepo;
import afg.achat.afgApprovAchat.service.BonSortieService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/** Listes extraites sans choisir de statut : le cas courant, « tous les statuts ». */
@ExtendWith(MockitoExtension.class)
class ExtractionSansStatutTest {

    @Mock private DemandeMereService demandeMereService;
    @Mock private PaiementDirectRepo paiementDirectRepo;
    @Mock private BonSortieService bonSortieService;
    @Mock private BonSortieFilleRepo bonSortieFilleRepo;
    @InjectMocks private ExtractionListeService service;

    @Test
    void paiementsDirects() throws Exception {
        DemandeMere payee = demande("DA-1", DemandeMere.StatutTransmissionFinance.PAYEE);
        DemandeMere aTransmettre = demande("DA-2", DemandeMere.StatutTransmissionFinance.A_TRANSMETTRE);
        PaiementDirect paiement = new PaiementDirect();
        paiement.setDemande(payee);
        paiement.setMontantPaye(1500.0);
        when(demandeMereService.search(any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(payee, aTransmettre)));
        when(paiementDirectRepo.findByDemandeIdIn(any())).thenReturn(List.of(paiement));

        Extraction e = service.paiementsDirects(new ExtractionListeService.RechercheDemande(
                null, null, null, null, null, null, null, null, null, "desc"), null, new Utilisateur());

        assertNull(e.filtres());
        try (var classeur = new XSSFWorkbook(new ByteArrayInputStream(e.contenu()))) {
            var feuille = classeur.getSheet("Paiements directs");
            assertEquals(2, feuille.getLastRowNum());
            assertEquals("Payée", feuille.getRow(1).getCell(4).getStringCellValue());
            assertEquals(1500.0, feuille.getRow(1).getCell(12).getNumericCellValue());
        }
    }

    @Test
    void bonsDeSortie() {
        when(bonSortieService.rechercher(isNull(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Page.empty());
        assertEquals(0, service.bonsSortie(null, null, null, null, null, null, new Utilisateur()).nbLignes());
    }

    private static DemandeMere demande(String id, DemandeMere.StatutTransmissionFinance statut) {
        DemandeMere d = new DemandeMere();
        ReflectionTestUtils.setField(d, "id", id);
        d.setStatutTransmissionFinance(statut);
        return d;
    }
}
