package afg.achat.afgApprovAchat.service.demande;

import afg.achat.afgApprovAchat.model.Article;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeFille.TypeApprovisionnement;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieFilleRepo;
import afg.achat.afgApprovAchat.repository.demande.DemandeFilleRepo;
import afg.achat.afgApprovAchat.service.stock.LotStockService;
import afg.achat.afgApprovAchat.service.stock.ReservationStockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApprovisionnementLigneServiceTest {

    @Mock DemandeFilleRepo demandeFilleRepo;
    @Mock DemandeMereService demandeMereService;
    @Mock LotStockService lotStockService;
    @Mock ReservationStockService reservationStockService;
    @Mock BonSortieFilleRepo bonSortieFilleRepo;
    @Mock afg.achat.afgApprovAchat.service.util.PrixArticleService prixArticleService;
    @InjectMocks ApprovisionnementLigneService service;

    private DemandeMere demande;
    private DemandeFille ligne;

    @BeforeEach
    void setUp() {
        demande = new DemandeMere();
        org.springframework.test.util.ReflectionTestUtils.setField(demande, "id", "DEM1");
        demande.setStatut(StatutDemande.VALIDATION_N1);

        Article article = new Article();
        article.setCodeArticle("ART1");

        ligne = new DemandeFille();
        ligne.setId(1);
        ligne.setDemandeMere(demande);
        ligne.setArticle(article);
        ligne.setQuantite("10");
        ligne.setPrixUnitaire(500.0);
        ligne.setTypeApprovisionnement(TypeApprovisionnement.ACHAT);

        when(demandeFilleRepo.findById(1)).thenReturn(Optional.of(ligne));
        when(demandeFilleRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(reservationStockService.stockLibre(eq("ART1"), any())).thenReturn(8.0);
        when(lotStockService.getPrixFifo(eq("ART1"), anyDouble())).thenReturn(300.0);
        when(prixArticleService.getDernierPrixByArticle(any())).thenReturn(Optional.empty());
    }

    /** Deuxième ligne ACHAT du même article ART1, 5 demandés. */
    private DemandeFille ligne2() {
        DemandeFille l = new DemandeFille();
        l.setId(2);
        l.setDemandeMere(demande);
        l.setArticle(ligne.getArticle());
        l.setQuantite("5");
        l.setPrixUnitaire(500.0);
        l.setTypeApprovisionnement(TypeApprovisionnement.ACHAT);
        when(demandeFilleRepo.findById(2)).thenReturn(Optional.of(l));
        return l;
    }

    // ── Scission groupée ─────────────────────────────────────────────────────

    @Test
    void propositionPartageLeStockLibreEntreLesLignesDuMemeArticle() {
        DemandeFille l2 = ligne2();
        DemandeFille dejaStock = new DemandeFille();
        dejaStock.setId(3);
        dejaStock.setArticle(ligne.getArticle());
        dejaStock.setQuantite("2");
        dejaStock.setTypeApprovisionnement(TypeApprovisionnement.STOCK);
        when(demandeFilleRepo.findDemandeFilleByDemandeMere(demande)).thenReturn(List.of(l2, ligne, dejaStock));
        when(reservationStockService.stockLibre(eq("ART1"), any())).thenReturn(12.0);

        var p = service.proposer(demande);

        assertTrue(p.tauxConnu());
        assertEquals(2, p.lignes().size());                     // la ligne STOCK n'est pas proposée
        assertEquals(1, p.lignes().get(0).ligneId());
        assertEquals(10.0, p.lignes().get(0).qteProposee());     // ordre de saisie : la ligne 1 d'abord
        assertEquals(12.0, p.lignes().get(0).stockLibre());
        assertEquals(2.0, p.lignes().get(1).qteProposee());      // le reste pour la ligne 2
        assertEquals(2.0, p.lignes().get(1).stockLibre());
        assertEquals(300.0, p.lignes().get(0).prixUnitaireStock());
        verify(demandeFilleRepo, never()).save(any());
    }

    @Test
    void propositionSansPrixTantQueLeTauxEstInconnu() {
        afg.achat.afgApprovAchat.model.util.Devise eur = new afg.achat.afgApprovAchat.model.util.Devise();
        eur.setAcronyme("EUR");
        demande.appliquerDevise(eur, java.time.LocalDateTime.now());
        when(demandeFilleRepo.findDemandeFilleByDemandeMere(demande)).thenReturn(List.of(ligne));

        var p = service.proposer(demande);

        assertFalse(p.tauxConnu());
        assertNull(p.lignes().get(0).prixUnitaireStock());
        assertEquals(8.0, p.lignes().get(0).qteProposee());
    }

    @Test
    void scissionGroupeeServiceDeuxLignesEtRecalculeLeTotalUneFois() {
        DemandeFille l2 = ligne2();
        when(reservationStockService.stockLibre(eq("ART1"), any())).thenReturn(15.0);

        List<DemandeFille> servies = service.scinderLignes(demande, Map.of(1, 10.0, 2, 3.0));

        assertEquals(2, servies.size());
        assertEquals(TypeApprovisionnement.STOCK, ligne.getTypeApprovisionnement());   // totalité
        assertEquals(2.0, l2.getQuantite());                                             // partie : reste 2 à l'achat
        assertEquals(3.0, servies.get(1).getQuantite());
        verify(reservationStockService, times(1)).stockLibre(eq("ART1"), any());       // lu une fois, avant écriture
        verify(demandeMereService, times(1)).recalculerTotal(demande);
    }

    @Test
    void scissionGroupeeAuDelaDuStockPartageRefuseeSansEcriture() {
        ligne2();
        // 8 libres : 6 + 4 demandés sur ART1, chacun passerait seul
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.scinderLignes(demande, Map.of(1, 6.0, 2, 4.0)));
        assertTrue(e.getMessage().contains("ART1"));
        verify(demandeFilleRepo, never()).save(any());
        verify(demandeMereService, never()).recalculerTotal(any());
    }

    @Test
    void scissionGroupeeListeToutesLesLignesEnCause() {
        DemandeFille l2 = ligne2();
        l2.setTypeApprovisionnement(TypeApprovisionnement.STOCK);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.scinderLignes(demande, Map.of(1, 11.0, 2, 1.0)));
        assertTrue(e.getMessage().contains("Quantité stock invalide"));
        assertTrue(e.getMessage().contains("déjà servie depuis le stock"));
        verify(demandeFilleRepo, never()).save(any());
    }

    @Test
    void scissionGroupeeRefuseUneLigneDUneAutreDemande() {
        DemandeMere autre = new DemandeMere();
        org.springframework.test.util.ReflectionTestUtils.setField(autre, "id", "DEM2");
        ligne.setDemandeMere(autre);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.scinderLignes(demande, Map.of(1, 2.0)));
        assertTrue(e.getMessage().contains("n'appartient pas"));
        verify(demandeFilleRepo, never()).save(any());
    }

    @Test
    void scissionGroupeeExigeUnTauxConnu() {
        afg.achat.afgApprovAchat.model.util.Devise eur = new afg.achat.afgApprovAchat.model.util.Devise();
        eur.setAcronyme("EUR");
        demande.appliquerDevise(eur, java.time.LocalDateTime.now());

        assertThrows(IllegalArgumentException.class, () -> service.scinderLignes(demande, Map.of(1, 2.0)));
        verify(demandeFilleRepo, never()).save(any());
    }

    @Test
    void scissionGroupeeSansQuantiteRefusee() {
        assertThrows(IllegalArgumentException.class, () -> service.scinderLignes(demande, Map.of(1, 0.0)));
    }

    @Test
    void scissionGroupeePrixDeRepliDuDernierPrixConnu() {
        when(lotStockService.getPrixFifo(eq("ART1"), anyDouble())).thenThrow(new IllegalStateException("x"));
        afg.achat.afgApprovAchat.model.util.PrixArticle pa = new afg.achat.afgApprovAchat.model.util.PrixArticle();
        pa.setPrixUnitaire(420.0);
        when(prixArticleService.getDernierPrixByArticle("ART1")).thenReturn(Optional.of(pa));

        assertEquals(420.0, service.scinderLignes(demande, Map.of(1, 4.0)).get(0).getPrixUnitaire());
    }

    @Test
    void scissionPartielleGardeLAchatEtCreeUneLigneStock() {
        DemandeFille stock = service.scinder(1, 4, 0);

        assertEquals(6.0, ligne.getQuantite());
        assertEquals(TypeApprovisionnement.ACHAT, ligne.getTypeApprovisionnement());
        assertEquals(3000.0, ligne.getMontantEstime());
        assertNotSame(ligne, stock);
        assertEquals(4.0, stock.getQuantite());
        assertEquals(TypeApprovisionnement.STOCK, stock.getTypeApprovisionnement());
        assertEquals(300.0, stock.getPrixUnitaire());
        verify(demandeMereService).recalculerTotal(demande);
    }

    @Test
    void scissionTotaleAvecArrondiPasseLaLigneEnStock() {
        when(reservationStockService.stockLibre(eq("ART1"), any())).thenReturn(20.0);

        DemandeFille stock = service.scinder(1, 9.9999, 0);

        assertSame(ligne, stock);
        assertEquals(TypeApprovisionnement.STOCK, ligne.getTypeApprovisionnement());
        verify(demandeFilleRepo, times(1)).save(any());
    }

    @Test
    void scissionAuDelaDuStockLibreRefuseeSansEcriture() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.scinder(1, 9, 0));
        assertTrue(e.getMessage().startsWith("Stock insuffisant"));
        verify(demandeFilleRepo, never()).save(any());
    }

    @Test
    void demandeEnDeviseEtrangereLePrixFifoEstConverti() {
        afg.achat.afgApprovAchat.model.util.Devise eur = new afg.achat.afgApprovAchat.model.util.Devise();
        eur.setAcronyme("EUR");
        eur.setCoursAriary("5000");
        demande.appliquerDevise(eur, java.time.LocalDateTime.now());

        // 300 MGA (FIFO) = 0,06 EUR
        assertEquals(0.06, service.scinder(1, 4, 0).getPrixUnitaire(), 1e-9);
    }

    @Test
    void prixDeRepliSiLePrixFifoEchoue() {
        when(lotStockService.getPrixFifo(eq("ART1"), anyDouble())).thenThrow(new IllegalStateException("x"));
        assertEquals(450.0, service.scinder(1, 4, 450).getPrixUnitaire());
    }

    @Test
    void remettreEnAchatLibereLaLigneStock() {
        ligne.setTypeApprovisionnement(TypeApprovisionnement.STOCK);
        demande.setStatut(StatutDemande.VALIDE);
        when(bonSortieFilleRepo.sumQuantiteSortieByDemandeFille(ligne)).thenReturn(3.0);

        service.remettreEnAchat(1);

        assertEquals(TypeApprovisionnement.ACHAT, ligne.getTypeApprovisionnement());
        assertEquals(10.0, ligne.getQuantite()); // le reste à acheter (7) se calcule : demandé − sorti
        verify(demandeFilleRepo).save(ligne);
    }

    @Test
    void ligneEntierementSortieNePeutPasEtreRemiseALAchat() {
        ligne.setTypeApprovisionnement(TypeApprovisionnement.STOCK);
        when(bonSortieFilleRepo.sumQuantiteSortieByDemandeFille(ligne)).thenReturn(10.0);

        assertThrows(IllegalArgumentException.class, () -> service.remettreEnAchat(1));
        verify(demandeFilleRepo, never()).save(any());
    }

    @Test
    void ligneRefuseeNonModifiable() {
        ligne.setStatut(StatutDemande.REFUSE);
        assertThrows(IllegalArgumentException.class, () -> service.scinder(1, 2, 0));
        verify(demandeFilleRepo, never()).save(any());
    }
}
