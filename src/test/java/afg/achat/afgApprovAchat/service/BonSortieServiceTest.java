package afg.achat.afgApprovAchat.service;

import afg.achat.afgApprovAchat.model.Article;
import afg.achat.afgApprovAchat.model.Famille;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieFille;
import afg.achat.afgApprovAchat.model.bonSortie.BonSortieMere;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.stock.StockFille;
import afg.achat.afgApprovAchat.model.stock.StockMere;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieFilleRepo;
import afg.achat.afgApprovAchat.repository.bonSortie.BonSortieMereRepo;
import afg.achat.afgApprovAchat.repository.stock.StockFilleRepo;
import afg.achat.afgApprovAchat.repository.stock.StockMereRepo;
import afg.achat.afgApprovAchat.service.demande.DemandeFilleService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.securite.DomaineSortie;
import afg.achat.afgApprovAchat.service.stock.LotStockService;
import afg.achat.afgApprovAchat.service.stock.ReservationStockService;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.service.util.IdGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static afg.achat.afgApprovAchat.service.securite.DomaineSortie.TOUS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BonSortieServiceTest {

    @Mock BonSortieMereRepo bsMereRepo;
    @Mock BonSortieFilleRepo bsFilleRepo;
    @Mock DemandeFilleService demandeFilleService;
    @Mock DemandeMereService demandeMereService;
    @Mock StockFilleRepo stockFilleRepo;
    @Mock StockMereRepo stockMereRepo;
    @Mock LotStockService lotStockService;
    @Mock ReservationStockService reservationStockService;

    @InjectMocks BonSortieService service;

    private DemandeMere demande;
    private final Utilisateur mg = new Utilisateur();
    private final List<BonSortieFille> lignesEnregistrees = new ArrayList<>();
    // Lignes de la demande créées par ligne(...) : répartition du stock entre elles
    private final List<DemandeFille> lignesDemande = new ArrayList<>();
    private BonSortieMere bsEnregistre;

    @BeforeEach
    void setUp() {
        demande = new DemandeMere();
        var idGenerator = mock(IdGenerator.class);
        when(idGenerator.generateId(any(), any())).thenReturn("DM1");
        demande.setId(idGenerator);
        demande.setStatut(afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDE);

        // Les bons et leurs lignes sont « enregistrés » dans des listes en mémoire
        when(bsMereRepo.save(any())).thenAnswer(i -> {
            bsEnregistre = i.getArgument(0);
            return bsEnregistre;
        });
        when(bsMereRepo.findById(anyInt())).thenAnswer(i -> Optional.ofNullable(bsEnregistre));
        when(bsFilleRepo.save(any())).thenAnswer(i -> {
            lignesEnregistrees.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(bsFilleRepo.findByBonSortieMere(any())).thenAnswer(i -> lignesEnregistrees);
        when(bsFilleRepo.sumQuantiteSortieByDemandeFille(any())).thenReturn(0.0);
        when(stockMereRepo.findByDemandeMere(any())).thenReturn(Optional.of(new StockMere()));
        when(stockFilleRepo.findByStockMereAndArticle(any(), any())).thenReturn(Optional.empty());
        when(demandeFilleService.getDemandeFilleByDemandeMere(any())).thenAnswer(i -> lignesDemande);
        // Par défaut, aucune réservation : stock libre = stock des lots
        when(reservationStockService.stockLibre(anyString(), any()))
                .thenAnswer(i -> lotStockService.getStockDisponible(i.getArgument(0)));
        // Vraie répartition (lignes STOCK d'abord), appuyée sur le stockLibre simulé ci-dessus
        when(reservationStockService.repartirStockLibre(any(), any())).thenCallRealMethod();
    }

    @Test
    void pasDeSortieSiLaDemandeVientDEtreAnnulee() {
        ligne(10, "ART1", 3, 5);
        doAnswer(i -> {
            demande.setStatut(afg.achat.afgApprovAchat.model.util.StatutDemande.ANNULEE);
            return null;
        }).when(demandeMereService).verrouillerEtRelire(demande);
        assertThrows(IllegalStateException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 3.0), TOUS));
        verify(bsMereRepo, never()).save(any());
    }

    @Test
    void memeArticleSurDeuxLignesControleSurLeTotal() {
        // Ligne STOCK + ligne ACHAT du même article après scission : 3 + 3 > 5
        ligne(10, "ART1", 3, 5);
        ligne(11, "ART1", 3, 5);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 3.0, 11, 3.0), TOUS));
        assertTrue(e.getMessage().startsWith("Stock insuffisant"));
        verify(bsMereRepo, never()).save(any());
    }

    @Test
    void leSurplusCommandePourLeStockNeSortPasSurLaDemande() {
        // 10 demandées, 15 reçues : la demande ne sort que ses 10, puis elle est soldée
        DemandeFille df = ligne(10, "ART1", 10, 15);
        df.setTypeApprovisionnement(DemandeFille.TypeApprovisionnement.ACHAT);
        assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 15.0), TOUS));
        verify(lotStockService, never()).consommerStock(any(), anyDouble());

        service.creerEtConfirmer(demande, mg, null, Map.of(10, 10.0), TOUS);
        verify(lotStockService).consommerStock("ART1", 10.0);
    }

    @Test
    void stockReserveParUneAutreDemandeNeSortPas() {
        ligne(10, "ART1", 5, 100);
        when(reservationStockService.stockLibre(eq("ART1"), any())).thenReturn(2.0);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 3.0), TOUS));
        assertTrue(e.getMessage().contains("réservé"));
        verify(lotStockService, never()).consommerStock(any(), anyDouble());
    }

    @Test
    void uneLigneRefuseeNEmpechePasLaDemandeDEtreSoldee() {
        DemandeFille servie = ligne(10, "ART1", 5, 100);
        DemandeFille refusee = ligne(11, "ART2", 3, 100);
        refusee.setStatut(StatutDemande.REFUSE);
        when(demandeFilleService.getDemandeFilleByDemandeMere(any())).thenReturn(List.of(servie, refusee));
        when(bsFilleRepo.sumQuantiteSortieByDemandeFille(any())).thenAnswer(i -> lignesEnregistrees.stream()
                .filter(l -> l.getDemandeFille() == i.getArgument(0))
                .mapToDouble(BonSortieFille::getQuantiteSortie).sum());

        service.creerEtConfirmer(demande, mg, null, Map.of(10, 5.0), TOUS);

        assertEquals(DemandeMere.EtatLivraison.SOLDEE, demande.getEtatLivraison());
    }

    @Test
    void lignesSansQuantiteIgnoreesEtChaqueQuantiteSurSaLigne() {
        // Cas du bug : la ligne 11 n'a pas de stock (champ non envoyé ou à 0)
        ligne(10, "ART1", 5, 100);
        ligne(11, "ART2", 3, 0);
        ligne(12, "ART3", 4, 100);

        Map<Integer, Double> quantites = new LinkedHashMap<>();
        quantites.put(10, 2.0);
        quantites.put(11, 0.0);
        quantites.put(12, 4.0);

        BonSortieMere bs = service.creerEtConfirmer(demande, mg, " urgent ", quantites, TOUS);

        assertEquals(2, lignesEnregistrees.size());
        assertEquals("ART1", lignesEnregistrees.get(0).getArticle().getCodeArticle());
        assertEquals(2.0, lignesEnregistrees.get(0).getQuantiteSortie());
        assertEquals("ART3", lignesEnregistrees.get(1).getArticle().getCodeArticle());
        assertEquals(4.0, lignesEnregistrees.get(1).getQuantiteSortie());
        assertEquals(BonSortieMere.StatutBonSortie.CONFIRME, bs.getStatut());
        assertEquals("urgent", bs.getCommentaire());
        verify(lotStockService).consommerStock("ART1", 2.0);
        verify(lotStockService).consommerStock("ART3", 4.0);
        verify(lotStockService, never()).consommerStock(eq("ART2"), anyDouble());
    }

    @Test
    void aucuneQuantitePositiveRienNEstEnregistre() {
        ligne(10, "ART1", 5, 100);
        assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 0.0), TOUS));
        verify(bsMereRepo, never()).save(any());
    }

    @Test
    void stockInsuffisantRefuseAvantToutEnregistrement() {
        ligne(10, "ART1", 5, 1);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 3.0), TOUS));
        assertTrue(e.getMessage().startsWith("Stock insuffisant"));
        verify(bsMereRepo, never()).save(any());
        verify(lotStockService, never()).consommerStock(any(), anyDouble());
    }

    @Test
    void ligneDUneAutreDemandeRefusee() {
        DemandeFille autre = ligne(10, "ART1", 5, 100);
        DemandeMere autreDemande = new DemandeMere();
        var idGenerator = mock(IdGenerator.class);
        when(idGenerator.generateId(any(), any())).thenReturn("DM2");
        autreDemande.setId(idGenerator);
        autre.setDemandeMere(autreDemande);

        assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 1.0), TOUS));
        verify(bsMereRepo, never()).save(any());
    }

    @Test
    void quantiteSuperieureAuRestantRefusee() {
        ligne(10, "ART1", 5, 100);
        when(bsFilleRepo.sumQuantiteSortieByDemandeFille(any())).thenReturn(4.0);
        assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 2.0), TOUS));
        verify(lotStockService, never()).consommerStock(any(), anyDouble());
    }

    @Test
    void lesBrouillonsNeSontPasAffiches() {
        BonSortieMere brouillon = new BonSortieMere();
        brouillon.setStatut(BonSortieMere.StatutBonSortie.BROUILLON);
        BonSortieMere confirme = new BonSortieMere();
        confirme.setStatut(BonSortieMere.StatutBonSortie.CONFIRME);
        when(bsMereRepo.findByDemandeMere(demande)).thenReturn(List.of(brouillon, confirme));

        assertEquals(List.of(confirme), service.getBonSortieByDemande(demande));
    }

    @Test
    void laListeExclutLesBrouillonsEtCouvreToutLeDernierJour() {
        when(bsMereRepo.rechercher(any(), any(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        var pageable = org.springframework.data.domain.PageRequest.of(0, 20);

        // Sans statut, ou statut BROUILLON demandé : confirmés et annulés seulement
        service.rechercher(null, null, null, null, null, null, TOUS, pageable);
        service.rechercher(BonSortieMere.StatutBonSortie.BROUILLON, null, null, null, null, null, TOUS, pageable);
        verify(bsMereRepo, times(2)).rechercher(eq(BonSortieService.STATUTS_LISTE),
                any(), any(), eq(""), eq(""), eq(""), eq(true), anyBoolean(), eq(pageable));

        // Période : du début du premier jour à la fin du dernier ; textes nettoyés
        service.rechercher(BonSortieMere.StatutBonSortie.CONFIRME,
                java.time.LocalDate.of(2026, 11, 1), java.time.LocalDate.of(2026, 11, 18),
                " BS-DM1 ", null, "ART1", TOUS, pageable);
        verify(bsMereRepo).rechercher(eq(List.of(BonSortieMere.StatutBonSortie.CONFIRME)),
                eq(java.time.LocalDateTime.of(2026, 11, 1, 0, 0)),
                eq(java.time.LocalDate.of(2026, 11, 18).atTime(java.time.LocalTime.MAX)),
                eq("BS-DM1"), eq(""), eq("ART1"), eq(true), anyBoolean(), eq(pageable));
    }

    // ── Domaines : l'IT sort le matériel informatique, les Moyens Généraux le reste ──

    @Test
    void lItNeVoitDansLaListeQueLesBonsDeMaterielInformatique() {
        when(bsMereRepo.rechercher(any(), any(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        var pageable = org.springframework.data.domain.PageRequest.of(0, 20);

        service.rechercher(null, null, null, null, null, null, Set.of(DomaineSortie.IT), pageable);
        verify(bsMereRepo).rechercher(any(), any(), any(), any(), any(), any(), eq(false), eq(true), eq(pageable));

        service.rechercher(null, null, null, null, null, null, Set.of(DomaineSortie.MOYENS_GENERAUX), pageable);
        verify(bsMereRepo).rechercher(any(), any(), any(), any(), any(), any(), eq(false), eq(false), eq(pageable));

        // Aucun domaine : rien, sans requête
        assertTrue(service.rechercher(null, null, null, null, null, null, Set.of(), pageable).isEmpty());
        verify(bsMereRepo, times(2)).rechercher(any(), any(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any());
    }

    @Test
    void lItSortLeMaterielInformatique() {
        DemandeFille pc = ligne(10, "PC1", 2, 10);
        informatique(pc);

        service.creerEtConfirmer(demande, mg, null, Map.of(10, 2.0), Set.of(DomaineSortie.IT));

        assertEquals(1, lignesEnregistrees.size());
        verify(lotStockService).consommerStock("PC1", 2.0);
    }

    @Test
    void lesMoyensGenerauxNeSortentPasLeMaterielInformatique() {
        DemandeFille pc = ligne(10, "PC1", 2, 10);
        informatique(pc);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 2.0), Set.of(DomaineSortie.MOYENS_GENERAUX)));
        assertTrue(e.getMessage().contains("matériel informatique"));
        verify(bsMereRepo, never()).save(any());
        verify(lotStockService, never()).consommerStock(any(), anyDouble());
    }

    @Test
    void demandeMixteLItNeSortPasLesFournitures() {
        DemandeFille pc = ligne(10, "PC1", 2, 10);
        informatique(pc);
        ligne(11, "RAMETTE", 5, 10);

        // Une seule ligne hors domaine refuse tout le bon
        assertThrows(IllegalArgumentException.class,
                () -> service.creerEtConfirmer(demande, mg, null, Map.of(10, 2.0, 11, 5.0), Set.of(DomaineSortie.IT)));
        verify(bsMereRepo, never()).save(any());

        // Chaque service ne voit que ses lignes à sortir
        assertEquals(List.of(10), service.lignesASortir(demande, Set.of(DomaineSortie.IT)).stream()
                .map(l -> l.getDemandeFille().getId()).toList());
        assertEquals(List.of(11), service.lignesASortir(demande, Set.of(DomaineSortie.MOYENS_GENERAUX)).stream()
                .map(l -> l.getDemandeFille().getId()).toList());
    }

    @Test
    void resteASortirSelonLeDomaine() {
        demande.setStatut(StatutDemande.VALIDE);
        demande.setTypeDemande(afg.achat.afgApprovAchat.model.util.TypeDemande.FOURNITURE);
        DemandeFille pc = ligne(10, "PC1", 2, 10);
        informatique(pc);

        assertTrue(service.resteASortir(demande, Set.of(DomaineSortie.IT)));
        assertFalse(service.resteASortir(demande, Set.of(DomaineSortie.MOYENS_GENERAUX)));
    }

    @Test
    void unBonDeMaterielInformatiqueNeSAnnulePasParLesMoyensGeneraux() {
        bonConfirme();
        Article pc = new Article();
        pc.setCodeArticle("PC1");
        pc.setDesignation("Portable");
        pc.setFamille(familleInformatique());
        BonSortieFille l = new BonSortieFille();
        l.setArticle(pc);
        l.setQuantiteSortie(1.0);
        lignesEnregistrees.add(l);

        assertThrows(IllegalStateException.class,
                () -> service.annulerBonSortie(1, mg, "erreur", Set.of(DomaineSortie.MOYENS_GENERAUX)));
        verify(lotStockService, never()).restituerStock(any(), anyDouble(), anyDouble(), any());

        BonSortieMere annule = service.annulerBonSortie(1, mg, "erreur", Set.of(DomaineSortie.IT));
        assertEquals(BonSortieMere.StatutBonSortie.ANNULE, annule.getStatut());
    }

    private static Famille familleInformatique() {
        Famille f = new Famille("Matériels informatiques");
        f.setMaterielInformatique(true);
        return f;
    }

    private static void informatique(DemandeFille ligne) {
        ligne.getArticle().setFamille(familleInformatique());
    }

    @Test
    void annulationRemetEnStockEtRecalculeLaLivraison() {
        BonSortieMere bs = bonConfirme();
        Article article = new Article();
        article.setCodeArticle("ART1");
        BonSortieFille l = new BonSortieFille();
        l.setArticle(article);
        l.setQuantiteSortie(3.0);
        l.setPrixUnitaire(250.0);
        lignesEnregistrees.add(l);

        StockFille sf = new StockFille();
        sf.setSortie("5.0");
        when(stockFilleRepo.findByStockMereAndArticle(any(), eq(article))).thenReturn(Optional.of(sf));

        BonSortieMere annule = service.annulerBonSortie(1, mg, "  erreur de quantité ", TOUS);

        assertEquals(BonSortieMere.StatutBonSortie.ANNULE, annule.getStatut());
        assertEquals("erreur de quantité", annule.getMotifAnnulation());
        assertSame(mg, annule.getAnnulePar());
        assertNotNull(annule.getDateAnnulation());
        assertEquals(2.0, sf.getSortie());
        // Lot recréé au prix de la ligne, daté de la sortie annulée
        verify(lotStockService).restituerStock(article, 3.0, 250.0, bs.getDateConfirmation());
        verify(demandeMereService).saveDemandeMere(demande);
    }

    @Test
    void annulationSansMotifRefusee() {
        bonConfirme();
        assertThrows(IllegalArgumentException.class, () -> service.annulerBonSortie(1, mg, "  ", TOUS));
        verify(lotStockService, never()).restituerStock(any(), anyDouble(), anyDouble(), any());
    }

    @Test
    void seulUnBonConfirmePeutEtreAnnule() {
        BonSortieMere bs = bonConfirme();
        bs.setStatut(BonSortieMere.StatutBonSortie.ANNULE);
        assertThrows(IllegalStateException.class, () -> service.annulerBonSortie(1, mg, "doublon", TOUS));
        verify(lotStockService, never()).restituerStock(any(), anyDouble(), anyDouble(), any());
        verify(bsMereRepo, never()).save(any());
    }

    private BonSortieMere bonConfirme() {
        BonSortieMere bs = new BonSortieMere();
        bs.setId(1);
        bs.setNumeroBs("BS-DM1-1");
        bs.setDemandeMere(demande);
        bs.setStatut(BonSortieMere.StatutBonSortie.CONFIRME);
        bs.setDateConfirmation(java.time.LocalDateTime.of(2026, 11, 18, 10, 0));
        when(bsMereRepo.findByIdPourMiseAJour(1)).thenReturn(Optional.of(bs));
        return bs;
    }

    private DemandeFille ligne(int id, String codeArticle, double quantite, double stock) {
        Article article = new Article();
        article.setCodeArticle(codeArticle);
        article.setDesignation("Article " + codeArticle);

        DemandeFille df = new DemandeFille();
        df.setId(id);
        df.setArticle(article);
        df.setQuantite(String.valueOf(quantite));
        df.setPrixUnitaire(1000.0);
        df.setDemandeMere(demande);

        lignesDemande.add(df);
        when(demandeFilleService.getDemandeFilleById(id)).thenReturn(df);
        when(lotStockService.getStockDisponible(codeArticle)).thenReturn(stock);
        return df;
    }
}
