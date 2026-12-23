package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.ModeTraitement;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.util.TypeDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.CentreBudgetaireService;
import afg.achat.afgApprovAchat.service.demande.DemandeFilleService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.demande.ValidationDemandeService;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Role;
import afg.achat.afgApprovAchat.service.util.CommentaireFinanceService;
import afg.achat.afgApprovAchat.service.util.ModeTraitementService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WorkflowServiceTest {

    @Mock UtilisateurService utilisateurService;
    @Mock DemandeMereService demandeMereService;
    @Mock DemandeFilleService demandeFilleService;
    @Mock ValidationDemandeService validationDemandeService;
    @Mock PieceJointeWorkflowService pieceJointeService;
    @Mock CentreBudgetaireService centreBudgetaireService;
    @Mock ModeTraitementService modeTraitementService;
    @Mock CommentaireFinanceService commentaireFinanceService;
    @Mock EmailSenderService ess;

    @Mock afg.achat.afgApprovAchat.service.util.CoursOfficielService coursOfficielService;
    @Mock afg.achat.afgApprovAchat.service.demande.DeviseDemandeService deviseDemandeService;
    @Mock InterimService interimService;
    @InjectMocks WorkflowService service;

    private Utilisateur demandeur;
    private Utilisateur current;
    private DemandeMere demande;

    @BeforeEach
    void setUp() {
        demandeur = utilisateur(10);
        current = utilisateur(20);
        demande = new DemandeMere();
        var idGenerator = mock(afg.achat.afgApprovAchat.service.util.IdGenerator.class);
        when(idGenerator.generateId(any(), any())).thenReturn("DM1");
        demande.setId(idGenerator);
        demande.setDemandeur(demandeur);
        demande.setStatut(StatutDemande.CREE);

        when(utilisateurService.getIdsUtilisateurVisible(anyInt())).thenReturn(List.of(20));
        when(utilisateurService.getIdsUtilisateursAValider(any())).thenReturn(List.of());
        // Personne n'est remplacé, sauf dans les tests d'intérim
        when(interimService.avecInterimaires(any(), any())).thenAnswer(a -> a.<java.util.Collection<Utilisateur>>getArgument(0)
                .stream().map(u -> new InterimService.Destinataire(u, null)).toList());
        when(demandeFilleService.getDemandeFilleByDemandeMere(any())).thenReturn(List.of());
        when(pieceJointeService.enregistrerPourDemande(any(), any(), any())).thenReturn(List.of());
        when(pieceJointeService.enregistrerPourCodep(any(), any(), any())).thenReturn(List.of());
    }

    // ── Droits ───────────────────────────────────────────────────────────────

    @Test
    void nPlus1PeutDeciderALaCreation() {
        when(utilisateurService.getIdsUtilisateurVisible(20)).thenReturn(List.of(20, 10));
        DroitsDecision d = service.calculerDroits(demande, current, auth());
        assertTrue(d.estNPlus1());
        assertTrue(d.n1());
    }

    @Test
    void validateurAssignePeutDeciderALaCreation() {
        when(utilisateurService.getIdsUtilisateursAValider(20)).thenReturn(List.of(10));
        assertTrue(service.calculerDroits(demande, current, auth()).n1());
    }

    @Test
    void mgNePeutPasDeciderHorsDeSonEtape() {
        demande.setStatut(StatutDemande.VALIDATION_N2);
        DroitsDecision d = service.calculerDroits(demande, current, auth("ROLE_MOYENS_GENERAUX"));
        assertFalse(d.auMoinsUn());
    }

    @Test
    void chaqueRoleDecideASonEtape() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        assertTrue(service.calculerDroits(demande, current, auth("ROLE_MOYENS_GENERAUX")).mg());
        demande.setStatut(StatutDemande.DECISION_CODEP);
        assertTrue(service.calculerDroits(demande, current, auth("ROLE_MOYENS_GENERAUX", "ROLE_CHECKER")).codep());
        demande.setStatut(StatutDemande.VALIDATION_N2);
        assertTrue(service.calculerDroits(demande, current, auth("ROLE_CONTROLEUR")).controleur());
        demande.setStatut(StatutDemande.VALIDATION_N3);
        assertTrue(service.calculerDroits(demande, current, auth("ROLE_DFC")).dfc());
        demande.setStatut(StatutDemande.VALIDATION_N4);
        assertTrue(service.calculerDroits(demande, current, auth("ROLE_SG")).sg());
    }

    @Test
    void leDemandeurNeDecidePasDeSaPropreDemandeAvecSonRole() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        assertFalse(service.calculerDroits(demande, demandeur, auth("ROLE_MOYENS_GENERAUX")).mg());
        demande.setStatut(StatutDemande.DECISION_CODEP);
        assertFalse(service.calculerDroits(demande, demandeur, auth("ROLE_MOYENS_GENERAUX", "ROLE_CHECKER")).codep());
        demande.setStatut(StatutDemande.VALIDATION_N2);
        assertFalse(service.calculerDroits(demande, demandeur, auth("ROLE_CONTROLEUR")).controleur());
        demande.setStatut(StatutDemande.VALIDATION_N3);
        assertFalse(service.calculerDroits(demande, demandeur, auth("ROLE_DFC")).dfc());
        demande.setStatut(StatutDemande.VALIDATION_N4);
        assertFalse(service.calculerDroits(demande, demandeur, auth("ROLE_SG")).sg());
    }

    @Test
    void leDemandeurValidateurAssigneDeLuiMemeNeDecidePas() {
        when(utilisateurService.getIdsUtilisateursAValider(10)).thenReturn(List.of(10));
        assertFalse(service.calculerDroits(demande, demandeur, auth()).n1());
    }

    @Test
    void lAdminDecideDeSaPropreDemandeASonEtape() {
        demande.setStatut(StatutDemande.VALIDATION_N4);
        assertTrue(service.calculerDroits(demande, demandeur, auth("ROLE_SG", "ROLE_ADMIN")).sg());
    }

    @Test
    void leDemandeurSeVoitRefuserSaPropreValidation() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, demandeur, auth("ROLE_DFC"), cmd()));
        assertTrue(e.getMessage().startsWith("Vous ne pouvez pas décider de votre propre demande"));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void financeAccedeAuxPaiementsDirectsTransmisSeulement() {
        Authentication finance = auth("ROLE_FINANCE_CONSULT");
        demande.setStatutTransmissionFinance(DemandeMere.StatutTransmissionFinance.A_TRANSMETTRE);
        assertFalse(service.aAccesDemande(demande, current, finance));
        demande.setStatutTransmissionFinance(DemandeMere.StatutTransmissionFinance.TRANSMISE_FINANCE);
        assertTrue(service.aAccesDemande(demande, current, finance));
        // Annulée : la Finance garde l'accès seulement si elle l'avait reçue
        demande.setStatutTransmissionFinance(DemandeMere.StatutTransmissionFinance.ANNULEE);
        assertFalse(service.aAccesDemande(demande, current, finance));
        demande.setDateTransmissionFinance(java.time.LocalDateTime.of(2026, 12, 8, 10, 0));
        assertTrue(service.aAccesDemande(demande, current, finance));
    }

    @Test
    void utilisateurHorsHierarchieSansAcces() {
        assertFalse(service.aAccesDemande(demande, current, auth()));
    }

    // ── Intérim ──────────────────────────────────────────────────────────────

    private Utilisateur titulaire(int id, String... roles) {
        Utilisateur t = utilisateur(id);
        t.setRoles(Arrays.stream(roles).map(r -> {
            Role role = new Role();
            role.setRole(r);
            return role;
        }).collect(java.util.stream.Collectors.toSet()));
        return t;
    }

    private void remplace(Utilisateur... titulaires) {
        when(interimService.titulairesRemplacesPar(current)).thenReturn(List.of(titulaires));
    }

    private void historique(ValidationDemande... lignes) {
        when(validationDemandeService.getHistorique(demande)).thenReturn(List.of(lignes));
    }

    private ValidationDemande approuvee(int etape, Utilisateur validateur, Utilisateur titulaire) {
        ValidationDemande v = new ValidationDemande();
        v.setEtape(etape);
        v.setValidateur(validateur);
        v.setTitulaire(titulaire);
        v.setDecision(ValidationDemande.DecisionValidation.APPROUVE);
        return v;
    }

    private DecisionDemande pour(Utilisateur t) {
        return new DecisionDemande("ok", null, null, null, null, null, null, null, t == null ? null : t.getId());
    }

    @Test
    void lInterimaireDecideAChaqueEtapeDuTitulaire() {
        remplace(titulaire(40, "MOYENS_GENERAUX", "CHECKER"));
        demande.setStatut(StatutDemande.VALIDATION_N1);
        assertTrue(service.calculerDroits(demande, current, auth()).mg());
        demande.setStatut(StatutDemande.DECISION_CODEP);
        assertTrue(service.calculerDroits(demande, current, auth()).codep());
        assertFalse(service.calculerDroits(demande, current, auth()).mg());
        remplace(titulaire(40, "CONTROLEUR"));
        demande.setStatut(StatutDemande.VALIDATION_N2);
        assertTrue(service.calculerDroits(demande, current, auth()).controleur());
        remplace(titulaire(40, "DFC"));
        demande.setStatut(StatutDemande.VALIDATION_N3);
        assertTrue(service.calculerDroits(demande, current, auth()).dfc());
        remplace(titulaire(40, "SG"));
        demande.setStatut(StatutDemande.VALIDATION_N4);
        DroitsDecision d = service.calculerDroits(demande, current, auth());
        assertTrue(d.sg());
        assertTrue(d.parInterim());
        assertTrue(service.aAccesDemande(demande, current, auth()));
    }

    @Test
    void lInterimaireDuNPlus1OuDuValidateurAssigneDecideALaCreation() {
        remplace(titulaire(40));
        when(utilisateurService.getIdsUtilisateurVisible(40)).thenReturn(List.of(40, 10));
        assertTrue(service.calculerDroits(demande, current, auth()).n1());
        when(utilisateurService.getIdsUtilisateurVisible(40)).thenReturn(List.of(40));
        when(utilisateurService.getIdsUtilisateursAValider(40)).thenReturn(List.of(10));
        assertTrue(service.calculerDroits(demande, current, auth()).n1());
    }

    @Test
    void unRoleComposeNeSeRepartitPasEntreLesDeuxPersonnes() {
        remplace(titulaire(40, "MOYENS_GENERAUX"));
        demande.setStatut(StatutDemande.DECISION_CODEP);
        assertFalse(service.calculerDroits(demande, current, auth("ROLE_CHECKER")).auMoinsUn());
    }

    @Test
    void niLaDemandeDeLInterimaireNiCelleDuTitulaire() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        remplace(titulaire(40, "DFC"));
        demande.setDemandeur(current);
        assertFalse(service.calculerDroits(demande, current, auth()).auMoinsUn());
        // Même pour l'administrateur : il décide au nom d'un autre
        assertFalse(service.calculerDroits(demande, current, auth("ROLE_ADMIN")).auMoinsUn());
        demande.setDemandeur(utilisateur(40));
        assertFalse(service.calculerDroits(demande, current, auth()).auMoinsUn());
    }

    @Test
    void lAuditNeDecidePasParInterim() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        remplace(titulaire(40, "DFC"));
        assertFalse(service.calculerDroits(demande, current, auth("ROLE_AUDIT")).auMoinsUn());
    }

    @Test
    void uneSeuleEtapeParPersonneQuandLUneEstParInterim() {
        Utilisateur dfc = titulaire(40, "DFC");
        demande.setStatut(StatutDemande.VALIDATION_N3);
        remplace(dfc);
        // Première étape en son nom, seconde par intérim
        historique(approuvee(StatutDemande.VALIDATION_N2, current, null));
        assertFalse(service.calculerDroits(demande, current, auth()).auMoinsUn());
        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth(), pour(dfc)));
        assertTrue(e.getMessage().contains("déjà décidé d'une autre étape"));
        // Première étape par intérim, seconde en son nom
        remplace();
        historique(approuvee(StatutDemande.VALIDATION_N2, current, dfc));
        assertFalse(service.calculerDroits(demande, current, auth("ROLE_DFC")).auMoinsUn());
        // Deux étapes en son nom : comme avant
        historique(approuvee(StatutDemande.VALIDATION_N2, current, null));
        assertTrue(service.calculerDroits(demande, current, auth("ROLE_DFC")).dfc());
    }

    @Test
    void modificationsEtCodepNeComptentPasCommeUneEtapeDecidee() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        remplace(titulaire(40, "DFC"));
        historique(approuvee(StatutDemande.VALIDATION_N1, current, null),            // prix saisi
                approuvee(StatutDemande.VALIDATION_N1, utilisateur(30), null),       // décision d'un autre
                approuvee(StatutDemande.DECISION_CODEP, current, null),
                approuvee(StatutDemande.VALIDATION_N3, current, null));              // étape en cours
        assertTrue(service.calculerDroits(demande, current, auth()).dfc());
    }

    @Test
    void leDroitPropreEstEnregistreEnSonNom() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        remplace(titulaire(40, "DFC"));
        service.approuver(demande, current, auth("ROLE_DFC"), cmd());
        verify(validationDemandeService).logValidation(demande, current, null, "ok", StatutDemande.VALIDATION_N3);
    }

    @Test
    void lInterimaireChoisitAuNomDeQuiEtLHistoriqueLeGarde() {
        Utilisateur a = titulaire(40, "DFC"), b = titulaire(41, "DFC");
        demande.setStatut(StatutDemande.VALIDATION_N3);
        remplace(a, b);
        assertEquals(List.of(a, b), service.calculerDroits(demande, current, auth()).titulaires());
        assertThrows(WorkflowException.class, () -> service.approuver(demande, current, auth(), pour(null)));
        assertThrows(WorkflowException.class, () -> service.approuver(demande, current, auth(), pour(utilisateur(99))));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());

        service.approuver(demande, current, auth(), pour(b));
        verify(validationDemandeService).logValidation(demande, current, b, "ok", StatutDemande.VALIDATION_N3);
    }

    @Test
    void leRefusParInterimGardeLeTitulaire() {
        Utilisateur a = titulaire(40, "SG");
        demande.setStatut(StatutDemande.VALIDATION_N4);
        remplace(a);
        service.rejeter(demande, current, auth(), pour(a));
        verify(validationDemandeService).logRefus(demande, current, a, "ok", StatutDemande.VALIDATION_N4);
    }

    @Test
    void lInterimTermineEntreLAffichageEtLaDecisionNeDonnePlusRien() {
        Utilisateur a = titulaire(40, "SG");
        demande.setStatut(StatutDemande.VALIDATION_N4);
        remplace(a);
        doAnswer(i -> { remplace(); return null; }).when(demandeMereService).verrouillerEtRelire(demande);
        assertThrows(WorkflowException.class, () -> service.approuver(demande, current, auth(), pour(a)));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void lInterimaireDuValideurSuivantEstPrevenu() {
        Utilisateur mg = utilisateur(30), interimaire = utilisateur(31);
        when(utilisateurService.getIdsUtilisateurVisible(20)).thenReturn(List.of(20, 10));
        doReturn(List.of(new InterimService.Destinataire(mg, null), new InterimService.Destinataire(interimaire, mg)))
                .when(interimService).avecInterimaires(any(), eq(demandeur));
        service.approuver(demande, current, auth(), cmd());
        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.CREE, StatutDemande.VALIDATION_N1, mg, null);
        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.CREE, StatutDemande.VALIDATION_N1, interimaire, mg);
    }

    @Test
    void celuiQuiNePeutPlusDeciderNEstPasPrevenu() {
        Utilisateur sg = utilisateur(30), interimaire = utilisateur(31), admin = titulaire(32, "ADMIN");
        demande.setStatut(StatutDemande.VALIDATION_N3);
        doAnswer(i -> { demande.setStatut(i.getArgument(1)); return null; })
                .when(demandeMereService).appliquerDecisionGlobale(eq(demande), anyInt());
        doReturn(List.of(new InterimService.Destinataire(sg, null), new InterimService.Destinataire(interimaire, sg),
                new InterimService.Destinataire(admin, null))).when(interimService).avecInterimaires(any(), eq(demandeur));
        // L'intérimaire a déjà tenu une étape, l'administrateur aussi (par intérim)
        historique(approuvee(StatutDemande.CREE, interimaire, null), approuvee(StatutDemande.VALIDATION_N1, admin, sg));

        service.approuver(demande, current, auth("ROLE_DFC"), cmd());

        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.VALIDATION_N3, StatutDemande.VALIDATION_N4, sg, null);
        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.VALIDATION_N3, StatutDemande.VALIDATION_N4, admin, null);
        verify(ess, never()).envoyerMailValidateur(any(), any(), anyInt(), anyInt(), eq(interimaire), any());
    }

    @Test
    void leSuperieurDuTitulaireValideLaDemandeDeLInterimaireEnSonNom() {
        when(interimService.demandeursASuppleer(current)).thenReturn(List.of(10));
        DroitsDecision d = service.calculerDroits(demande, current, auth());
        assertTrue(d.n1());
        assertFalse(d.parInterim());
        assertTrue(service.aAccesDemande(demande, current, auth()));
    }

    @Test
    void lInterimaireRelitUneDemandeQuIlADecidee() {
        demande.setStatut(StatutDemande.VALIDE);
        historique(approuvee(StatutDemande.VALIDATION_N4, current, utilisateur(40)));
        assertTrue(service.aAccesDemande(demande, current, auth()));
    }

    // ── Approbation ──────────────────────────────────────────────────────────

    @Test
    void sansDroitLaDecisionEstRefusee() {
        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth(), cmd()));
        assertEquals("Cette demande ne peut pas être traitée par vous.", e.getMessage());
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void approbationN1PasseAuxMGEtLesNotifie() {
        when(utilisateurService.getIdsUtilisateurVisible(20)).thenReturn(List.of(20, 10));
        Utilisateur mg = utilisateur(30);
        when(utilisateurService.getUtilisateursByRole("MOYENS_GENERAUX")).thenReturn(List.of(mg));

        service.approuver(demande, current, auth(), cmd());

        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N1);
        verify(validationDemandeService).logValidation(demande, current, null, "ok", StatutDemande.CREE);
        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.CREE, StatutDemande.VALIDATION_N1, mg, null);
    }

    @Test
    void mgSansModeTraitementNEcritRien() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        DecisionDemande cmd = new DecisionDemande("ok", fichiers(), "OPEX", null, null, null, null, null);

        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_MOYENS_GENERAUX"), cmd));

        assertEquals("Le mode de traitement est obligatoire.", e.getMessage());
        verify(pieceJointeService, never()).enregistrerPourDemande(any(), any(), any());
        verify(validationDemandeService, never()).journaliser(any(), any(), any(), anyInt(), any());
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void mgSansCoursOfficielNEcritRien() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        doThrow(new WorkflowException("cours à valider")).when(coursOfficielService).exiger(demande);
        Authentication mg = auth("ROLE_MOYENS_GENERAUX");
        DecisionDemande cmd = new DecisionDemande("ok", null, "OPEX", null, "1", null, null, null);

        assertThrows(WorkflowException.class, () -> service.approuver(demande, current, mg, cmd));
        assertThrows(WorkflowException.class,
                () -> service.envoyerAuCodep(demande, current, mg, "OPEX", null, null, null, null));

        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void passageForceParLAdminExigeAussiLeCoursOfficiel() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        afg.achat.afgApprovAchat.model.util.Devise usd = new afg.achat.afgApprovAchat.model.util.Devise();
        usd.setAcronyme("USD");
        demande.setDevise(usd);
        doThrow(new WorkflowException("cours à valider")).when(deviseDemandeService).figerCours(demande);

        assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_ADMIN"), cmd()));

        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void mgAvecLigneSansPrixNEcritRien() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        DemandeFille sansPrix = new DemandeFille();
        sansPrix.setStatut(StatutDemande.VALIDATION_N1);
        when(demandeFilleService.getDemandeFilleByDemandeMere(demande)).thenReturn(List.of(sansPrix));

        DecisionDemande cmd = new DecisionDemande("ok", null, "OPEX", null, "1", null, null, null);
        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_MOYENS_GENERAUX"), cmd));

        assertTrue(e.getMessage().startsWith("Impossible de valider : les articles suivants"));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void mgValideApplique_typePrioriteEtMode() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        demande.setPriorite(DemandeMere.PrioriteDemande.P2);
        ModeTraitement mode = new ModeTraitement();
        mode.setLibelle("Achat");
        when(modeTraitementService.getModeTraitementById(1)).thenReturn(mode);

        DecisionDemande cmd = new DecisionDemande("ok", null, "capex", "P0", "1", null, null, null);
        String message = service.approuver(demande, current, auth("ROLE_MOYENS_GENERAUX"), cmd);

        assertEquals("Demande validée par les Moyens Généraux (N2).", message);
        assertEquals(DemandeMere.NatureDemande.CAPEX, demande.getNatureDemande());
        assertEquals(DemandeMere.PrioriteDemande.P0, demande.getPriorite());
        assertSame(mode, demande.getModeTraitement());
        verify(demandeMereService).recalculerTotal(demande);
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N2);
    }

    @Test
    void controleurSansCommentaireNEcritRien() {
        demande.setStatut(StatutDemande.VALIDATION_N2);
        DecisionDemande cmd = new DecisionDemande("ok", null, null, null, null, "5", "  ", null);

        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_CONTROLEUR"), cmd));

        assertEquals("Le commentaire du contrôleur de gestion est obligatoire.", e.getMessage());
        verify(commentaireFinanceService, never()).insertCommentaireFinance(any());
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void controleurSansLigneBudgetaireMessageClair() {
        demande.setStatut(StatutDemande.VALIDATION_N2);
        DecisionDemande cmd = new DecisionDemande("ok", null, null, null, null, null, "avis", null);
        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_CONTROLEUR"), cmd));
        assertEquals("Ligne budgétaire obligatoire pour le contrôleur de gestion.", e.getMessage());
    }

    @Test
    void controleurValideRattacheLaLigneBudgetaire() {
        demande.setStatut(StatutDemande.VALIDATION_N2);
        CentreBudgetaire cb = new CentreBudgetaire();
        when(centreBudgetaireService.getCentreBudgetaireById(5)).thenReturn(cb);

        service.approuver(demande, current, auth("ROLE_CONTROLEUR"),
                new DecisionDemande("ok", null, null, null, null, "5", "avis", null));

        assertSame(cb, demande.getCentreBudgetaire());
        verify(commentaireFinanceService).insertCommentaireFinance(any());
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N3);
    }

    @Test
    void codepNotifieLesControleurs() {
        demande.setStatut(StatutDemande.DECISION_CODEP);
        Utilisateur controleur = utilisateur(40);
        when(utilisateurService.getUtilisateursByRole("CONTROLEUR")).thenReturn(List.of(controleur));

        service.approuver(demande, current, auth("ROLE_MOYENS_GENERAUX", "ROLE_CHECKER"), cmd());

        verify(pieceJointeService).enregistrerPourCodep(any(), eq(demande), eq("PV_CODEP"));
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N2);
        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.DECISION_CODEP,
                StatutDemande.VALIDATION_N2, controleur, null);
    }

    @Test
    void validationSGPrepareLaTransmissionFinance() {
        demande.setStatut(StatutDemande.VALIDATION_N4);
        service.approuver(demande, current, auth("ROLE_SG"), cmd());

        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDE);
        verify(demandeMereService).preparerTransmissionFinance(demande);
        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.VALIDATION_N4, StatutDemande.VALIDE, null, null);
    }

    @Test
    void adminForceLeCodepVersLeControleur() {
        demande.setStatut(StatutDemande.DECISION_CODEP);
        service.approuver(demande, current, auth("ROLE_ADMIN"), cmd());
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N2);
    }

    @Test
    void adminForceVersValidePrepareLaTransmissionFinance() {
        demande.setStatut(StatutDemande.VALIDATION_N4);
        service.approuver(demande, current, auth("ROLE_ADMIN"), cmd());
        verify(demandeMereService).preparerTransmissionFinance(demande);
    }

    @Test
    void adminNeFaitPasAvancerUneDemandeClose() {
        demande.setStatut(StatutDemande.VALIDE);
        assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_ADMIN"), cmd()));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void pieceJointeRefuseeBloqueLaValidation() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        doThrow(new WorkflowException("Fichier refusé")).when(pieceJointeService).verifierFormats(any());

        assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_DFC"), cmd()));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    // ── Type de demande ──────────────────────────────────────────────────────

    @Test
    void fournitureEstValideeParLeControleur() {
        demande.setTypeDemande(TypeDemande.FOURNITURE);
        demande.setStatut(StatutDemande.VALIDATION_N2);
        when(centreBudgetaireService.getCentreBudgetaireById(5)).thenReturn(new CentreBudgetaire());

        String message = service.approuver(demande, current, auth("ROLE_CONTROLEUR"),
                new DecisionDemande("ok", null, null, null, null, "5", "avis", null));

        assertEquals("Demande validée et finalisée par le contrôleur de gestion.", message);
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDE);
        verify(demandeMereService, never()).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N3);
        verify(demandeMereService).preparerTransmissionFinance(demande);
        verify(ess).envoyerMailValidateur(demande, current, StatutDemande.VALIDATION_N2, StatutDemande.VALIDE, null, null);
        verify(utilisateurService, never()).getUtilisateursByRole("DFC");
    }

    @Test
    void fournitureGardeLesControlesDuControleur() {
        demande.setTypeDemande(TypeDemande.FOURNITURE);
        demande.setStatut(StatutDemande.VALIDATION_N2);

        assertThrows(WorkflowException.class, () -> service.approuver(demande, current,
                auth("ROLE_CONTROLEUR"), new DecisionDemande("ok", null, null, null, null, null, "avis", null)));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void fourniturePasseParLesMGPuisLeControleur() {
        demande.setTypeDemande(TypeDemande.FOURNITURE);
        demande.setStatut(StatutDemande.VALIDATION_N1);
        // Le type de demande impose le mode de traitement (matériel → M.G. avec bon de commande)
        when(modeTraitementService.getModeImpose(TypeDemande.FOURNITURE)).thenReturn(new ModeTraitement());

        service.approuver(demande, current, auth("ROLE_MOYENS_GENERAUX"),
                new DecisionDemande("ok", null, "OPEX", null, "1", null, null, null));

        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N2);
        assertEquals(TypeDemande.FOURNITURE, demande.getTypeDemande());
    }

    @Test
    void demandeSansTypeSuitLeCircuitStandard() {
        demande.setTypeDemande(null);
        demande.setStatut(StatutDemande.VALIDATION_N2);
        when(centreBudgetaireService.getCentreBudgetaireById(5)).thenReturn(new CentreBudgetaire());

        service.approuver(demande, current, auth("ROLE_CONTROLEUR"),
                new DecisionDemande("ok", null, null, null, null, "5", "avis", null));

        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N3);
    }

    @Test
    void adminForceUneFournitureDuControleurVersValide() {
        demande.setTypeDemande(TypeDemande.FOURNITURE);
        demande.setStatut(StatutDemande.VALIDATION_N2);

        service.approuver(demande, current, auth("ROLE_ADMIN"), cmd());

        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDE);
        verify(demandeMereService).preparerTransmissionFinance(demande);
    }

    @Test
    void fournitureViaCodepRevientAuControleurPuisEstValidee() {
        demande.setTypeDemande(TypeDemande.FOURNITURE);
        demande.setStatut(StatutDemande.DECISION_CODEP);

        service.approuver(demande, current, auth("ROLE_MOYENS_GENERAUX", "ROLE_CHECKER"), cmd());

        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.VALIDATION_N2);
    }

    // ── Rejet ────────────────────────────────────────────────────────────────

    @Test
    void rejetSansCommentaireRefuse() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        DecisionDemande cmd = new DecisionDemande("  ", null, null, null, null, null, null, null);
        assertThrows(WorkflowException.class,
                () -> service.rejeter(demande, current, auth("ROLE_DFC"), cmd));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void rejetJournaliseEtRefuse() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        service.rejeter(demande, current, auth("ROLE_DFC"), cmd());

        verify(validationDemandeService).logRefus(demande, current, null, "ok", StatutDemande.VALIDATION_N3);
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.REFUSE);
        verify(ess).sendEmail(any());
    }

    // ── Envoi au CODEP ───────────────────────────────────────────────────────

    @Test
    void envoiCodepReserveAuxMGALEtapeMG() {
        demande.setStatut(StatutDemande.VALIDATION_N2);
        assertThrows(WorkflowException.class, () -> service.envoyerAuCodep(
                demande, current, auth("ROLE_MOYENS_GENERAUX"), "OPEX", null, null, null, null));
    }

    @Test
    void envoiCodepMarqueLaDemande() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        service.envoyerAuCodep(demande, current, auth("ROLE_MOYENS_GENERAUX"), "OPEX", "P1",null, null, null);

        assertTrue(demande.getViaCodep());
        assertEquals(DemandeMere.NatureDemande.OPEX, demande.getNatureDemande());
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.DECISION_CODEP);
    }

    @Test
    void envoiCodepPrevientChaqueValideurDuCodepEtSonInterimaire() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        Utilisateur a = utilisateur(30), b = utilisateur(31), interimaire = utilisateur(32);
        when(utilisateurService.getUtilisateursByRole("MOYENS_GENERAUX+CHECKER")).thenReturn(List.of(a, b));
        doReturn(List.of(new InterimService.Destinataire(a, null), new InterimService.Destinataire(b, null),
                new InterimService.Destinataire(interimaire, a))).when(interimService).avecInterimaires(List.of(a, b), demandeur);

        service.envoyerAuCodep(demande, current, auth("ROLE_MOYENS_GENERAUX"), "OPEX", "P1", null, null, null);

        int mg = StatutDemande.VALIDATION_N1, codep = StatutDemande.DECISION_CODEP;
        verify(ess).envoyerMailValidateur(demande, current, mg, codep, a, null);
        verify(ess).envoyerMailValidateur(demande, current, mg, codep, b, null);
        verify(ess).envoyerMailValidateur(demande, current, mg, codep, interimaire, a);
        verifyNoMoreInteractions(ess);
    }

    @Test
    void envoiCodepConserveLeModeDeTraitementRenseigne() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        ModeTraitement mode = new ModeTraitement();
        mode.setLibelle("Achat");
        when(modeTraitementService.getModeTraitementById(1)).thenReturn(mode);

        service.envoyerAuCodep(demande, current, auth("ROLE_MOYENS_GENERAUX"), "OPEX", "P1","1", null, null);

        assertSame(mode, demande.getModeTraitement());
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.DECISION_CODEP);
    }

    @Test
    void envoiCodepSansModeDeTraitementResteAccepte() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        service.envoyerAuCodep(demande, current, auth("ROLE_MOYENS_GENERAUX"), "OPEX", "P1","", null, null);

        assertNull(demande.getModeTraitement());
        assertTrue(demande.getViaCodep());
    }

    // ── Décisions simultanées ────────────────────────────────────────────────

    /** Un autre valideur a décidé entre l'affichage de la fiche et l'envoi : la relecture le révèle. */
    private void autreValideurPasseA(int statut) {
        doAnswer(i -> { demande.setStatut(statut); return null; })
                .when(demandeMereService).verrouillerEtRelire(demande);
    }

    @Test
    void secondeDecisionSurLaMemeEtapeRefusee() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        autreValideurPasseA(StatutDemande.VALIDATION_N4);

        assertThrows(WorkflowException.class, () -> service.approuver(demande, current, auth("ROLE_DFC"), cmd()));
        assertThrows(WorkflowException.class, () -> service.rejeter(demande, current, auth("ROLE_DFC"), cmd()));

        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
        verify(validationDemandeService, never()).logRefus(any(), any(), any(), any(), anyInt());
    }

    @Test
    void adminNeDecidePasDUneEtapeQuIlNAPasVue() {
        demande.setStatut(StatutDemande.VALIDATION_N3);
        autreValideurPasseA(StatutDemande.VALIDATION_N4);
        DecisionDemande cmd = new DecisionDemande("ok", null, null, null, null, null, null,
                StatutDemande.VALIDATION_N3);

        WorkflowException e = assertThrows(WorkflowException.class,
                () -> service.approuver(demande, current, auth("ROLE_ADMIN"), cmd));

        assertTrue(e.getMessage().startsWith("Cette demande a déjà été traitée"));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void lAdminNeRejettePasUneDemandeTerminee() {
        for (int statut : new int[]{StatutDemande.VALIDE, StatutDemande.REFUSE, StatutDemande.ANNULEE}) {
            demande.setStatut(statut);
            assertThrows(WorkflowException.class, () -> service.rejeter(demande, current, auth("ROLE_ADMIN"), cmd()));
        }
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
    }

    @Test
    void envoiAuCodepRefuseSiUnAutreMgADejaValide() {
        demande.setStatut(StatutDemande.VALIDATION_N1);
        autreValideurPasseA(StatutDemande.VALIDATION_N2);

        assertThrows(WorkflowException.class, () -> service.envoyerAuCodep(
                demande, current, auth("ROLE_MOYENS_GENERAUX"), "OPEX", null, null, null, null));
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
        verifyNoInteractions(ess);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static Utilisateur utilisateur(int id) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setMail("u" + id + "@test.local");
        return u;
    }

    private static Authentication auth(String... roles) {
        return new UsernamePasswordAuthenticationToken("u", null,
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }

    private static DecisionDemande cmd() {
        return new DecisionDemande("ok", null, null, null, null, null, null, null);
    }

    private static MultipartFile[] fichiers() {
        return new MultipartFile[]{
                new MockMultipartFile("piecesJointes", "devis.pdf", "application/pdf", new byte[]{1})
        };
    }
}
