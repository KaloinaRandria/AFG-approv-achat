package afg.achat.afgApprovAchat.service.bonCommande;

import afg.achat.afgApprovAchat.model.Article;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeFille;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.EtapeValidation;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.StatutBonCommande;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.fournisseur.Fournisseur;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonCommande.BonCommandeMereRepo;
import afg.achat.afgApprovAchat.service.ArticleService;
import afg.achat.afgApprovAchat.service.fournisseur.AdresseFournisseurService;
import afg.achat.afgApprovAchat.service.fournisseur.FournisseurService;
import afg.achat.afgApprovAchat.service.fournisseur.ResponsableFournisseurService;
import afg.achat.afgApprovAchat.service.util.IdGenerator;
import afg.achat.afgApprovAchat.service.workflow.WorkflowException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BonCommandeManuelServiceTest {

    @Mock BonCommandeMereRepo bonCommandeMereRepo;
    @Mock FournisseurService fournisseurService;
    @Mock AdresseFournisseurService adresseFournisseurService;
    @Mock ResponsableFournisseurService responsableFournisseurService;
    @Mock ArticleService articleService;
    @Mock IdGenerator idGenerator;
    @Mock afg.achat.afgApprovAchat.service.demande.DemandeFilleService demandeFilleService;
    @Mock afg.achat.afgApprovAchat.service.demande.DemandeMereService demandeMereService;
    @Mock BesoinAchatService besoinAchatService;
    // Par défaut lireDevise renvoie null : bon en ariary
    @Mock afg.achat.afgApprovAchat.service.util.DeviseService deviseService;

    @Mock afg.achat.afgApprovAchat.service.util.CoursOfficielService coursOfficielService;
    @Mock afg.achat.afgApprovAchat.service.interim.InterimService interimService;
    @InjectMocks BonCommandeManuelService service;

    private final Authentication createur = auth("ROLE_MOYENS_GENERAUX", "ROLE_MAKER");
    private final Authentication validateurMg = auth("ROLE_MOYENS_GENERAUX", "ROLE_CHECKER");
    private final Authentication sg = auth("ROLE_SG");
    private Utilisateur current;
    // Valideurs distincts du créateur : quatre yeux
    private final Utilisateur agentMg = utilisateur(2);
    private final Utilisateur agentSg = utilisateur(3);
    private BonCommandeMere bc;

    @BeforeEach
    void setUp() {
        current = new Utilisateur();
        current.setId(1);

        Fournisseur fournisseur = new Fournisseur();
        fournisseur.setId(7);
        when(fournisseurService.getFournisseurById(7)).thenReturn(Optional.of(fournisseur));
        when(adresseFournisseurService.getAdresseActuel(anyInt())).thenReturn(Optional.empty());
        when(responsableFournisseurService.getResponsableActuel(anyInt())).thenReturn(Optional.empty());
        when(idGenerator.generateNumeroBC()).thenReturn("13112026-1");
        when(bonCommandeMereRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        // Bon manuel en brouillon, avec une ligne (l'identifiant vient du générateur)
        bc = new BonCommandeMere();
        when(idGenerator.generateId(any(), any())).thenReturn("BC9");
        bc.setId(idGenerator);
        when(idGenerator.generateId(any(), any())).thenReturn("BC1");
        bc.setStatut(StatutBonCommande.BROUILLON);
        bc.setFournisseur(fournisseur);
        bc.getLignes().add(new BonCommandeFille());
        when(bonCommandeMereRepo.findById("BC9")).thenReturn(Optional.of(bc));
        when(bonCommandeMereRepo.verrouiller("BC9")).thenReturn(Optional.of(bc));
    }

    // ── Saisie ───────────────────────────────────────────────────────────────

    @Test
    void creationEnBrouillonAvecCalculDesMontants() {
        BonCommandeMere cree = service.enregistrer(saisie(null, 15.0, 20.0,
                ligne("Caisson lumineux", "2", "1 500,50"), ligne("Habillage mur", "1", "1000")), current, createur);

        assertEquals("BC1", cree.getId());
        assertEquals("13112026-1", cree.getNumero());
        assertEquals(StatutBonCommande.BROUILLON, cree.getStatut());
        assertSame(current, cree.getCreateur());
        assertTrue(cree.estManuel());
        assertEquals(2, cree.getLignes().size());
        assertEquals(3001.0, cree.getLignes().get(0).getMontantHT(), 0.001);

        assertEquals(4001.0, cree.getMontantHT(), 0.001);
        // 4001 − 15 % = 3400,85 ; + 20 % de TVA = 4081,02
        assertEquals(4081.02, cree.getMontantTTC(), 0.001);
        assertEquals(15.0, cree.getRemise());
    }

    @Test
    void lesLignesVidesSontIgnorees() {
        BonCommandeMere cree = service.enregistrer(saisie(null, null, null,
                ligne("Prestation", "1", "500"), new SaisieBonCommande.Ligne("", "", "", "Unité", "")),
                current, createur);
        assertEquals(1, cree.getLignes().size());
    }

    @Test
    void articleConcerneFacultatifMaisDoitExister() {
        Article article = new Article();
        when(articleService.getArticleByCodeArticle("ART1")).thenReturn(Optional.of(article));
        when(articleService.getArticleByCodeArticle("INCONNU")).thenReturn(Optional.empty());

        BonCommandeMere cree = service.enregistrer(saisie(null, null, null,
                new SaisieBonCommande.Ligne("Ecran", "ART1", "1", "Unité", "100")), current, createur);
        assertSame(article, cree.getLignes().get(0).getArticle());

        assertThrows(WorkflowException.class, () -> service.enregistrer(saisie(null, null, null,
                new SaisieBonCommande.Ligne("Ecran", "INCONNU", "1", "Unité", "100")), current, createur));
    }

    @Test
    void saisieIncompleteRefuseeSansRienEnregistrer() {
        assertThrows(WorkflowException.class,
                () -> service.enregistrer(saisie(null, null, null), current, createur));
        assertThrows(WorkflowException.class,
                () -> service.enregistrer(saisie(null, null, null, ligne("", "1", "10")), current, createur));
        assertThrows(WorkflowException.class,
                () -> service.enregistrer(saisie(null, null, null, ligne("Prestation", "0", "10")), current, createur));
        assertThrows(WorkflowException.class,
                () -> service.enregistrer(saisie(null, 150.0, null, ligne("Prestation", "1", "10")), current, createur));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void seulUnCreateurPeutSaisir() {
        assertThrows(WorkflowException.class, () -> service.enregistrer(
                saisie(null, null, null, ligne("Prestation", "1", "10")), current, sg));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void modificationRemplaceLesLignesDuBrouillon() {
        BonCommandeMere modifie = service.enregistrer(saisie("BC9", null, null,
                ligne("Nouvelle ligne", "3", "10")), current, createur);

        assertSame(bc, modifie);
        assertEquals(1, modifie.getLignes().size());
        assertEquals("Nouvelle ligne", modifie.getLignes().get(0).getDesignation());
        assertEquals(30.0, modifie.getMontantTTC(), 0.001);
    }

    @Test
    void unBonSoumisNEstPlusModifiable() {
        bc.setStatut(StatutBonCommande.EN_ATTENTE_VALIDATION);
        bc.setEtapeValidation(EtapeValidation.MG);
        assertThrows(WorkflowException.class, () -> service.enregistrer(
                saisie("BC9", null, null, ligne("Prestation", "1", "10")), current, createur));
    }

    @Test
    void unBonIssuDUneDemandeSuitLeMemeCircuitMaisSeCompleteAilleurs() {
        bc.setDemandeMere(new DemandeMere());
        // Pas de formulaire du bon manuel pour un bon issu d'une demande
        assertFalse(BonCommandeManuelService.peutModifier(bc, createur));
        // Seuls les Moyens Généraux (ou l'admin) le soumettent : pas le S.G.
        assertThrows(WorkflowException.class, () -> service.soumettre("BC9", current, sg));

        service.soumettre("BC9", current, auth("ROLE_MOYENS_GENERAUX"));
        assertEquals(EtapeValidation.MG, bc.getEtapeValidation());
    }

    @Test
    void sansCoursOfficielLeBonResteEnBrouillon() {
        doThrow(new WorkflowException("cours à valider")).when(coursOfficielService).figer(bc);
        assertThrows(WorkflowException.class, () -> service.soumettre("BC9", current, createur));
        assertEquals(StatutBonCommande.BROUILLON, bc.getStatut());
    }

    @Test
    void lesMoyensGenerauxPeuventCreerUnBonManuel() {
        Authentication mg = auth("ROLE_MOYENS_GENERAUX");
        assertTrue(BonCommandeManuelService.peutCreer(mg));
        BonCommandeMere cree = service.enregistrer(saisie(null, null, null, ligne("Prestation", "1", "10")), current, mg);
        assertEquals(StatutBonCommande.BROUILLON, cree.getStatut());
        assertFalse(BonCommandeManuelService.peutCreer(sg));
    }

    @Test
    void soumissionImpossibleSansFournisseur() {
        bc.setFournisseur(null);
        assertThrows(WorkflowException.class, () -> service.soumettre("BC9", current, createur));
        assertEquals(StatutBonCommande.BROUILLON, bc.getStatut());
    }

    @Test
    void texteTropLongRefuse() {
        SaisieBonCommande trop = new SaisieBonCommande(null, "7", "x".repeat(300), null, null,
                null, null, null, null, null, List.of(ligne("Prestation", "1", "10")));
        assertThrows(WorkflowException.class, () -> service.enregistrer(trop, current, createur));
    }

    // ── Lien avec les lignes de demandes ─────────────────────────────────────

    @Test
    void ligneLieePrendLArticleDeLaDemandeDansLaLimiteDuReste() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = ligneDemande(50, afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDE);
        when(besoinAchatService.resteACommander(df, null)).thenReturn(6.0);

        BonCommandeMere cree = service.enregistrer(saisie(null, null, null,
                new SaisieBonCommande.Ligne("Ecran", "AUTRE", "6", "Unité", "100", "50"),
                ligne("Prestation libre", "1", "10")), current, createur);

        BonCommandeFille liee = cree.getLignes().get(0);
        assertSame(df, liee.getDemandeFille());
        assertSame(df.getArticle(), liee.getArticle()); // le code saisi « AUTRE » est ignoré
        assertNull(cree.getLignes().get(1).getDemandeFille());
        verify(articleService, never()).getArticleByCodeArticle("AUTRE");
    }

    @Test
    void pasDeCommandeAuDelaDuResteMemeEnRepetantLaLigne() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = ligneDemande(50, afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDE);
        when(besoinAchatService.resteACommander(df, null)).thenReturn(6.0);

        WorkflowException e = assertThrows(WorkflowException.class, () -> service.enregistrer(saisie(null, null, null,
                new SaisieBonCommande.Ligne("Ecran", null, "4", "Unité", "100", "50"),
                new SaisieBonCommande.Ligne("Ecran (suite)", null, "3", "Unité", "100", "50")), current, createur));
        assertTrue(e.getMessage().contains("il ne reste que 6"));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void enModificationLeResteNeCompteQueLesAutresBons() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = ligneDemande(50, afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDE);
        when(besoinAchatService.resteACommander(df, "BC9")).thenReturn(5.0);

        service.enregistrer(saisie("BC9", null, null,
                new SaisieBonCommande.Ligne("Ecran", null, "5", "Unité", "100", "50")), current, createur);
        verify(besoinAchatService).resteACommander(df, "BC9");
    }

    @Test
    void ligneDUneDemandeNonValideeRefusee() {
        ligneDemande(50, afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDATION_N2);
        assertThrows(WorkflowException.class, () -> service.enregistrer(saisie(null, null, null,
                new SaisieBonCommande.Ligne("Ecran", null, "1", "Unité", "100", "50")), current, createur));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void ligneDUneAncienneDemandeRefusee() {
        // Ancienne demande : type STANDARD, ou sans type (créée avant l'ajout du type)
        for (afg.achat.afgApprovAchat.model.util.TypeDemande type :
                new afg.achat.afgApprovAchat.model.util.TypeDemande[]{afg.achat.afgApprovAchat.model.util.TypeDemande.STANDARD, null}) {
            afg.achat.afgApprovAchat.model.demande.DemandeFille df =
                    ligneDemande(50, afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDE);
            df.getDemandeMere().setTypeDemande(type);
            WorkflowException e = assertThrows(WorkflowException.class, () -> service.enregistrer(saisie(null, null, null,
                    new SaisieBonCommande.Ligne("Ecran", null, "1", "Unité", "100", "50")), current, createur));
            assertTrue(e.getMessage().contains("pas une demande de matériel"));
        }
        verify(bonCommandeMereRepo, never()).save(any());
    }

    // ── Surplus commandé pour réapprovisionner le stock ──────────────────────

    /** Ligne de demande de 10 souris ; {@code reste} est ce qu'il reste à commander hors du bon en cours. */
    private afg.achat.afgApprovAchat.model.demande.DemandeFille souris(int id, double reste) {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df =
                ligneDemande(id, afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDE);
        when(besoinAchatService.resteACommander(eq(df), any())).thenReturn(reste);
        return df;
    }

    private static SaisieBonCommande.Ligne ligneSouris(String quantite, int demandeFilleId, String resteAffiche) {
        return new SaisieBonCommande.Ligne("Souris", null, quantite, "Unité", "100",
                String.valueOf(demandeFilleId), resteAffiche);
    }

    private static List<Double> quantites(List<BonCommandeFille> lignes) {
        return lignes.stream().map(BonCommandeFille::getQuantiteCommandee).toList();
    }

    @Test
    void quinzeCommandesPourDixDemandesDontCinqPourLeStock() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = souris(50, 10);

        BonCommandeMere cree = service.enregistrer(saisie(null, 10.0, 20.0, ligneSouris("15", 50, "10.0")),
                current, createur);

        // La demande n'est commandée que pour son besoin : son reste à commander tombe à 0, jamais en dessous
        assertEquals(List.of(10.0, 5.0), quantites(cree.getLignes()));
        BonCommandeFille demande = cree.getLignes().get(0);
        BonCommandeFille stock = cree.getLignes().get(1);
        assertSame(df, demande.getDemandeFille());
        assertNull(stock.getDemandeFille());
        assertSame(df.getArticle(), stock.getArticle());
        assertSame(cree, stock.getBonCommandeMere());
        assertEquals(5, stock.getQuantiteRestante());
        assertEquals(1000, demande.getMontantHT(), 0.001);
        assertEquals(500, stock.getMontantHT(), 0.001);

        // Montants sur les 15 : 1500 − 10 % + 20 % de TVA
        assertEquals(1500, cree.getMontantHT(), 0.001);
        assertEquals(1620, cree.getMontantTTC(), 0.001);

        // Une seule ligne de 15 pour le fournisseur
        List<LigneImprimee> imprimees = LigneImprimee.regrouper(cree.getLignes());
        assertEquals(1, imprimees.size());
        assertEquals(15, imprimees.get(0).quantite());
        assertEquals(5, imprimees.get(0).getQuantiteReappro());
    }

    @Test
    void leSurplusEstCompteDansLaContreValeurEnAriary() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = souris(50, 10);
        afg.achat.afgApprovAchat.model.util.Devise eur = devise(2, "EUR", 5000);
        df.getDemandeMere().appliquerDevise(eur, java.time.LocalDateTime.now());
        when(deviseService.lireDevise(any())).thenReturn(eur);

        BonCommandeMere cree = service.enregistrer(saisie(null, null, null, ligneSouris("15", 50, "10")),
                current, createur);
        assertEquals(1500.0 * 5000, cree.enAriary(cree.getMontantHT()), 0.001);
    }

    @Test
    void leSurplusSeCalculeSurLeResteEtNonSurLaQuantiteDemandee() {
        souris(50, 4); // 6 déjà sortis ou commandés sur 10
        BonCommandeMere cree = service.enregistrer(saisie(null, null, null, ligneSouris("6.3", 50, "4")),
                current, createur);
        assertEquals(List.of(4.0, 2.3), quantites(cree.getLignes()));
    }

    @Test
    void sansDepassementLaLigneNEstPasSeparee() {
        souris(50, 10);
        assertEquals(List.of(10.0), quantites(service.enregistrer(
                saisie(null, null, null, ligneSouris("10", 50, "10")), current, createur).getLignes()));
        assertEquals(List.of(7.0), quantites(service.enregistrer(
                saisie(null, null, null, ligneSouris("7", 50, "10")), current, createur).getLignes()));
    }

    @Test
    void lesSurplusSontEnFinDeBonPourServirLesDemandesDAbord() {
        souris(50, 10);
        souris(51, 3);
        BonCommandeMere cree = service.enregistrer(saisie(null, null, null,
                ligneSouris("15", 50, "10"), ligneSouris("3", 51, "3")), current, createur);
        assertEquals(List.of(10.0, 3.0, 5.0), quantites(cree.getLignes()));
        assertNull(cree.getLignes().get(2).getDemandeFille());
    }

    @Test
    void uneDemandeDejaCouverteNeSeCommandePasUneDeuxiemeFois() {
        souris(50, 0);
        WorkflowException e = assertThrows(WorkflowException.class, () -> service.enregistrer(
                saisie(null, null, null, ligneSouris("15", 50, "0")), current, createur));
        assertTrue(e.getMessage().contains("il ne reste rien à commander"));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void unResteQuiADiminuePendantLaSaisieNeDevientPasDuSurplus() {
        // Formulaire ouvert avec 10 à commander ; un autre bon en a pris 4 entre-temps
        souris(50, 6);
        WorkflowException e = assertThrows(WorkflowException.class, () -> service.enregistrer(
                saisie(null, null, null, ligneSouris("10", 50, "10")), current, createur));
        assertTrue(e.getMessage().contains("de 10 à 6"));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void uneLigneDeDemandeRepeteeNAcceptePasDeSurplus() {
        souris(50, 10);
        assertThrows(WorkflowException.class, () -> service.enregistrer(saisie(null, null, null,
                ligneSouris("10", 50, "10"), ligneSouris("5", 50, "10")), current, createur));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void laQuantiteDUneLigneDeDemandeResteStrictementPositive() {
        souris(50, 10);
        for (String quantite : List.of("0", "-5", "", "NaN", "Infinity")) {
            assertThrows(WorkflowException.class, () -> service.enregistrer(
                    saisie(null, null, null, ligneSouris(quantite, 50, "10")), current, createur), quantite);
        }
        verify(bonCommandeMereRepo, never()).save(any());
    }

    @Test
    void laDeuxiemeLigneLibreDuMemeArticleFonctionneToujours() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = souris(50, 10);
        when(articleService.getArticleByCodeArticle("ART7")).thenReturn(Optional.of(df.getArticle()));
        BonCommandeMere cree = service.enregistrer(saisie(null, null, null, ligneSouris("10", 50, "10"),
                new SaisieBonCommande.Ligne("Souris", "ART7", "5", "Unité", "100")), current, createur);
        assertEquals(List.of(10.0, 5.0), quantites(cree.getLignes()));
        assertNull(cree.getLignes().get(1).getDemandeFille());
    }

    @Test
    void enModificationLaLigneEstReunieEtRedonneLesMemesQuantites() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = souris(50, 10);
        service.enregistrer(saisie("BC9", null, null, ligneSouris("15", 50, "10"), ligne("Pose", "1", "10")),
                current, createur);
        assertEquals(List.of(10.0, 1.0, 5.0), quantites(bc.getLignes()));

        java.util.Map<Integer, Double> restes = service.restesACommander(bc);
        assertEquals(java.util.Map.of(50, 10.0), restes);
        List<BonCommandeFille> formulaire = BonCommandeManuelService.lignesPourSaisie(bc, restes);
        assertEquals(List.of(15.0, 1.0), quantites(formulaire));
        assertSame(df, formulaire.get(0).getDemandeFille());
        // L'affichage ne modifie pas le bon
        assertEquals(List.of(10.0, 1.0, 5.0), quantites(bc.getLignes()));

        // Ramener la quantité à 10 supprime le réapprovisionnement
        service.enregistrer(saisie("BC9", null, null, ligneSouris("10", 50, "10")), current, createur);
        assertEquals(List.of(10.0), quantites(bc.getLignes()));
    }

    @Test
    void pasDeReunionQuandLeBesoinNEstPasCouvertOuLePrixDiffere() {
        // 8 pour la demande (reste 10) et 5 pour le stock : réunis, ils donneraient 10 + 3
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = souris(50, 10);
        when(articleService.getArticleByCodeArticle("ART7")).thenReturn(Optional.of(df.getArticle()));
        service.enregistrer(saisie("BC9", null, null, ligneSouris("8", 50, "10"),
                new SaisieBonCommande.Ligne("Souris", "ART7", "5", "Unité", "100")), current, createur);
        assertEquals(List.of(8.0, 5.0),
                quantites(BonCommandeManuelService.lignesPourSaisie(bc, service.restesACommander(bc))));

        service.enregistrer(saisie("BC9", null, null, ligneSouris("10", 50, "10"),
                new SaisieBonCommande.Ligne("Souris", "ART7", "5", "Unité", "90")), current, createur);
        assertEquals(List.of(10.0, 5.0),
                quantites(BonCommandeManuelService.lignesPourSaisie(bc, service.restesACommander(bc))));
    }

    // ── Devise ───────────────────────────────────────────────────────────────

    private static afg.achat.afgApprovAchat.model.util.Devise devise(int id, String code, double cours) {
        afg.achat.afgApprovAchat.model.util.Devise d = new afg.achat.afgApprovAchat.model.util.Devise();
        d.setId(id);
        d.setAcronyme(code);
        d.setCoursAriary(String.valueOf(cours));
        return d;
    }

    @Test
    void leBonCopieLaDeviseEtSonCoursDuJour() {
        when(deviseService.lireDevise("2")).thenReturn(devise(2, "EUR", 5272));
        SaisieBonCommande s = saisie(null, null, null, ligne("Prestation", "2", "100"));
        SaisieBonCommande enEuros = new SaisieBonCommande(s.id(), s.fournisseurId(), s.referenceFournisseur(),
                s.dateLivraisonPrevue(), s.lieuLivraison(), s.modalitePaiement(), s.referenceApprobation(),
                s.description(), s.tauxRemise(), s.tauxTVA(), s.lignes(), "2");

        BonCommandeMere cree = service.enregistrer(enEuros, current, createur);

        assertEquals("EUR", cree.getCodeDevise());
        assertEquals(5272.0, cree.getTauxChange());
        assertNotNull(cree.getDateTaux());
        assertEquals(200.0 * 5272, cree.enAriary(cree.getMontantHT()), 0.001);
    }

    @Test
    void uneLigneDeDemandeDansUneAutreDeviseEstRefusee() {
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = ligneDemande(50, afg.achat.afgApprovAchat.model.util.StatutDemande.VALIDE);
        df.getDemandeMere().appliquerDevise(devise(2, "EUR", 5272), java.time.LocalDateTime.now());
        when(besoinAchatService.resteACommander(df, null)).thenReturn(6.0);

        // Bon en ariary (devise non choisie) avec une ligne d'une demande en euros
        WorkflowException e = assertThrows(WorkflowException.class, () -> service.enregistrer(saisie(null, null, null,
                new SaisieBonCommande.Ligne("Ecran", null, "1", "Unité", "100", "50")), current, createur));
        assertTrue(e.getMessage().contains("même devise"));
        verify(bonCommandeMereRepo, never()).save(any());
    }

    private afg.achat.afgApprovAchat.model.demande.DemandeFille ligneDemande(int id, int statutDemande) {
        DemandeMere dm = new DemandeMere();
        IdGenerator gen = mock(IdGenerator.class);
        when(gen.generateId(any(), any())).thenReturn("DM7");
        dm.setId(gen);
        dm.setStatut(statutDemande);
        dm.setTypeDemande(afg.achat.afgApprovAchat.model.util.TypeDemande.FOURNITURE);

        Article article = new Article();
        article.setCodeArticle("ART7");
        afg.achat.afgApprovAchat.model.demande.DemandeFille df = new afg.achat.afgApprovAchat.model.demande.DemandeFille();
        df.setId(id);
        df.setDemandeMere(dm);
        df.setArticle(article);
        df.setStatut(statutDemande);
        df.setQuantite("10");
        when(demandeFilleService.getDemandeFilleById(id)).thenReturn(df);
        return df;
    }

    // ── Circuit de validation ────────────────────────────────────────────────

    @Test
    void circuitCompletCreateurPuisMgPuisSg() {
        service.soumettre("BC9", current, createur);
        assertEquals(StatutBonCommande.EN_ATTENTE_VALIDATION, bc.getStatut());
        assertEquals(EtapeValidation.MG, bc.getEtapeValidation());
        assertSame(current, bc.getSoumisPar());

        service.valider("BC9", agentMg, validateurMg, null);
        assertEquals(StatutBonCommande.EN_ATTENTE_VALIDATION, bc.getStatut());
        assertEquals(EtapeValidation.SG, bc.getEtapeValidation());
        assertSame(agentMg, bc.getValideMgPar());
        assertNotNull(bc.getDateValidationMg());

        service.valider("BC9", agentSg, sg, null);
        assertEquals(StatutBonCommande.VALIDE, bc.getStatut());
        assertNull(bc.getEtapeValidation());
        assertSame(agentSg, bc.getValideSgPar());
        assertEquals("Validé", bc.getLibelleStatut());
    }

    @Test
    void chaqueEtapeEstReserveeASonRole() {
        service.soumettre("BC9", current, createur);

        // À l'étape MG : ni le S.G. ni le créateur ne valident
        assertThrows(WorkflowException.class, () -> service.valider("BC9", agentSg, sg, null));
        assertThrows(WorkflowException.class, () -> service.valider("BC9", current, createur, null));

        service.valider("BC9", agentMg, validateurMg, null);

        // À l'étape S.G. : le validateur MG ne valide plus
        assertThrows(WorkflowException.class, () -> service.valider("BC9", agentMg, validateurMg, null));
        assertEquals(EtapeValidation.SG, bc.getEtapeValidation());
    }

    @Test
    void unBrouillonNeSeValidePas() {
        assertThrows(WorkflowException.class, () -> service.valider("BC9", agentMg, validateurMg, null));
    }

    @Test
    void soumissionReserveeAuCreateurEtAuxBonsAvecLignes() {
        assertThrows(WorkflowException.class, () -> service.soumettre("BC9", current, sg));

        bc.getLignes().clear();
        assertThrows(WorkflowException.class, () -> service.soumettre("BC9", current, createur));
        assertEquals(StatutBonCommande.BROUILLON, bc.getStatut());
    }

    @Test
    void rejetRenvoieEnBrouillonAvecLeMotif() {
        service.soumettre("BC9", current, createur);
        service.valider("BC9", agentMg, validateurMg, null);

        assertThrows(WorkflowException.class, () -> service.rejeter("BC9", agentSg, sg, "  ", null));
        service.rejeter("BC9", agentSg, sg, " Montant à revoir ", null);

        assertEquals(StatutBonCommande.BROUILLON, bc.getStatut());
        assertNull(bc.getEtapeValidation());
        assertEquals("Montant à revoir", bc.getMotifRejet());
        assertSame(agentSg, bc.getRejetePar());
    }

    @Test
    void nouvelleSoumissionEffaceLeRejetEtLesValidations() {
        service.soumettre("BC9", current, createur);
        service.valider("BC9", agentMg, validateurMg, null);
        service.rejeter("BC9", agentSg, sg, "Montant à revoir", null);

        service.soumettre("BC9", current, createur);

        assertEquals(EtapeValidation.MG, bc.getEtapeValidation());
        assertNull(bc.getMotifRejet());
        assertNull(bc.getValideMgPar());
    }

    @Test
    void adminAgitAChaqueEtape() {
        Authentication admin = auth("ROLE_ADMIN");
        service.soumettre("BC9", current, admin);
        service.valider("BC9", current, admin, null);
        service.valider("BC9", current, admin, null);
        assertEquals(StatutBonCommande.VALIDE, bc.getStatut());
    }

    // ── Quatre yeux ──────────────────────────────────────────────────────────

    @Test
    void leCreateurNeValidePasSonPropreBonMemeAvecLeRoleDeLEtape() {
        bc.setCreateur(agentMg);
        service.soumettre("BC9", current, createur);

        assertFalse(BonCommandeManuelService.peutValider(bc, agentMg, validateurMg));
        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.valider("BC9", agentMg, validateurMg, null));
        assertTrue(e.getMessage().contains("une autre personne doit le valider"));
        assertThrows(WorkflowException.class, () -> service.rejeter("BC9", agentMg, validateurMg, "Motif", null));
        assertEquals(EtapeValidation.MG, bc.getEtapeValidation());
    }

    @Test
    void celuiQuiASoumisNeValidePasNonPlusALEtapeSg() {
        service.soumettre("BC9", agentSg, createur);
        service.valider("BC9", agentMg, validateurMg, null);

        assertFalse(BonCommandeManuelService.peutValider(bc, agentSg, sg));
        assertThrows(WorkflowException.class, () -> service.valider("BC9", agentSg, sg, null));

        Utilisateur autreSg = utilisateur(4);
        assertTrue(BonCommandeManuelService.peutValider(bc, autreSg, sg));
        service.valider("BC9", autreSg, sg, null);
        assertEquals(StatutBonCommande.VALIDE, bc.getStatut());
    }

    @Test
    void lAdministrateurValideUnBonQuIlASoumis() {
        Authentication admin = auth("ROLE_ADMIN");
        service.soumettre("BC9", current, admin);
        assertTrue(BonCommandeManuelService.peutValider(bc, current, admin));
    }

    @Test
    void annulationDUnBrouillonParLeCreateur() {
        assertThrows(WorkflowException.class, () -> service.annuler("BC9", sg));
        service.annuler("BC9", createur);
        assertEquals(StatutBonCommande.ANNULE, bc.getStatut());
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static SaisieBonCommande saisie(String id, Double tauxRemise, Double tauxTVA,
                                            SaisieBonCommande.Ligne... lignes) {
        return new SaisieBonCommande(id, "7", "DEVIS-1", "2026-12-01", "IVATO",
                "70% à la commande", "CODEP 007/26", "BRANDING", tauxRemise, tauxTVA, List.of(lignes));
    }

    private static SaisieBonCommande.Ligne ligne(String designation, String quantite, String prix) {
        return new SaisieBonCommande.Ligne(designation, null, quantite, "Unité", prix);
    }

    private static Utilisateur utilisateur(int id) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        return u;
    }

    private static Authentication auth(String... roles) {
        return new UsernamePasswordAuthenticationToken("u", null,
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }

    // ── Intérim ──────────────────────────────────────────────────────────────

    private static Utilisateur avecRoles(int id, String... roles) {
        Utilisateur u = utilisateur(id);
        u.setRoles(Arrays.stream(roles).map(r -> {
            var role = new afg.achat.afgApprovAchat.model.utilisateur.Role();
            role.setRole(r);
            return role;
        }).collect(java.util.stream.Collectors.toSet()));
        return u;
    }

    private final Authentication sansRole = auth("ROLE_USER");

    private void remplace(Utilisateur interimaire, Utilisateur... titulaires) {
        when(interimService.titulairesRemplacesPar(interimaire)).thenReturn(List.of(titulaires));
    }

    @Test
    void lInterimaireValideAuNomDuTitulaire() {
        Utilisateur checker = avecRoles(20, "MOYENS_GENERAUX", "CHECKER");
        Utilisateur remplacant = utilisateur(21);
        remplace(remplacant, checker);
        service.soumettre("BC9", current, createur);

        assertTrue(service.consulteParInterim(bc, remplacant));
        // Il doit dire au nom de qui
        assertThrows(WorkflowException.class, () -> service.valider("BC9", remplacant, sansRole, null));
        assertThrows(WorkflowException.class, () -> service.valider("BC9", remplacant, sansRole, 99));
        service.valider("BC9", remplacant, sansRole, 20);

        assertEquals(EtapeValidation.SG, bc.getEtapeValidation());
        assertSame(remplacant, bc.getValideMgPar());
        assertSame(checker, bc.getValideMgPour());
        assertTrue(service.consulteParInterim(bc, remplacant));   // il garde la lecture de ce qu'il a décidé
    }

    @Test
    void leRoleComposeDoitEtrePorteEnEntierParLeTitulaire() {
        Utilisateur remplacant = utilisateur(21);
        remplace(remplacant, avecRoles(20, "MOYENS_GENERAUX"));
        service.soumettre("BC9", current, createur);
        assertThrows(WorkflowException.class, () -> service.valider("BC9", remplacant, sansRole, 20));
    }

    @Test
    void quatreYeuxPourLInterimaireEtPourLeTitulaire() {
        service.soumettre("BC9", current, createur);
        // Le créateur remplace le valideur
        remplace(current, avecRoles(20, "MOYENS_GENERAUX", "CHECKER"));
        assertFalse(service.droits(bc, current, createur).autorise());
        // Le titulaire remplacé est le créateur
        Utilisateur remplacant = utilisateur(21);
        remplace(remplacant, avecRoles(1, "MOYENS_GENERAUX", "CHECKER"));
        assertFalse(service.droits(bc, remplacant, sansRole).autorise());
    }

    @Test
    void unePersonneNeTientPasLesDeuxEtapesSiLUneEstParInterim() {
        Utilisateur titulaireSg = avecRoles(30, "SG");
        service.soumettre("BC9", current, createur);
        // M.G. en son nom, puis S.G. par intérim
        service.valider("BC9", agentMg, validateurMg, null);
        remplace(agentMg, titulaireSg);
        assertTrue(service.droits(bc, agentMg, validateurMg).dejaDecide());
        assertThrows(WorkflowException.class, () -> service.valider("BC9", agentMg, validateurMg, 30));

        // M.G. par intérim, puis S.G. en son nom
        bc.setValideMgPar(agentSg);
        bc.setValideMgPour(avecRoles(20, "MOYENS_GENERAUX", "CHECKER"));
        assertThrows(WorkflowException.class, () -> service.valider("BC9", agentSg, sg, null));
    }

    @Test
    void leRejetParInterimEstTraceEtEffaceALaNouvelleSoumission() {
        Utilisateur checker = avecRoles(20, "MOYENS_GENERAUX", "CHECKER");
        Utilisateur remplacant = utilisateur(21);
        remplace(remplacant, checker);
        service.soumettre("BC9", current, createur);
        service.rejeter("BC9", remplacant, sansRole, "Prix à revoir", 20);
        assertSame(checker, bc.getRejetePour());
        service.soumettre("BC9", current, createur);
        assertNull(bc.getRejetePour());
    }

    @Test
    void lAuditNeDecideJamaisParInterim() {
        Utilisateur auditeur = utilisateur(40);
        remplace(auditeur, avecRoles(20, "MOYENS_GENERAUX", "CHECKER"));
        service.soumettre("BC9", current, createur);
        assertFalse(service.droits(bc, auditeur, auth("ROLE_AUDIT")).autorise());
    }

    /** Rappel du matin : sans connexion, et pour un seul titulaire. */
    @Test
    void aDeciderParInterimSansConnexion() {
        Utilisateur checker = avecRoles(20, "MOYENS_GENERAUX", "CHECKER");
        Utilisateur remplacant = utilisateur(21);
        remplace(remplacant, checker);
        service.soumettre("BC9", current, createur);
        when(bonCommandeMereRepo.findByStatutOrderByDateSoumissionAsc(StatutBonCommande.EN_ATTENTE_VALIDATION)).thenReturn(List.of(bc));
        assertEquals(List.of(bc), service.aDeciderParInterim(remplacant, null, checker));
        assertTrue(service.aDeciderParInterim(remplacant, null, utilisateur(50)).isEmpty());
    }

    /** Liste « à valider » : mêmes bons que ceux que la fiche permet de décider. */
    @Test
    void aDeciderEcarteLeBonDontLaPersonneADejaDecideParInterim() {
        when(bonCommandeMereRepo.findByStatutOrderByDateSoumissionAsc(StatutBonCommande.EN_ATTENTE_VALIDATION)).thenReturn(List.of(bc));
        Utilisateur checker = avecRoles(20, "MOYENS_GENERAUX", "CHECKER");
        Utilisateur remplacant = utilisateur(21);
        remplace(remplacant, checker, avecRoles(30, "SG"));
        service.soumettre("BC9", current, createur);
        assertEquals(List.of(bc), service.aDecider(remplacant, sansRole));
        assertTrue(service.aDecider(current, createur).isEmpty());   // il l'a créé et soumis

        service.valider("BC9", remplacant, sansRole, 20);
        assertTrue(service.aDecider(remplacant, sansRole).isEmpty());
        assertEquals(List.of(bc), service.aDecider(agentSg, sg));
    }
}
