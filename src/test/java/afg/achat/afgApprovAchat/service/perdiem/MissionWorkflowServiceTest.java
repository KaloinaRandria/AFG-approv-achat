package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.perdiem.CompteurOrdreMission;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.model.utilisateur.Role;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.CentreBudgetaireRepo;
import afg.achat.afgApprovAchat.repository.perdiem.CompteurOrdreMissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.ValidationMissionRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MissionWorkflowServiceTest {

    @Mock MissionRepo missionRepo;
    @Mock ValidationMissionRepo validationRepo;
    @Mock CompteurOrdreMissionRepo compteurRepo;
    @Mock CentreBudgetaireRepo centreBudgetaireRepo;
    @Mock MissionNotificationService notificationService;
    @Mock VerrouMission verrouMission;
    @Mock MissionReglementService reglementService;
    @Mock afg.achat.afgApprovAchat.service.interim.InterimService interimService;

    @InjectMocks MissionWorkflowService service;

    private final Authentication drhAuth = auth("ROLE_RH", "ROLE_CHECKER");
    private final Authentication rhMakerAuth = auth("ROLE_RH", "ROLE_MAKER");
    private final Authentication controleurAuth = auth("ROLE_CONTROLEUR");
    private final Authentication sgAuth = auth("ROLE_SG");
    private final Authentication collaborateurAuth = auth("ROLE_USER");

    private Utilisateur missionnaire;
    private Utilisateur gestionnaireRh;
    private Utilisateur drh;
    private Utilisateur controleur;
    private Utilisateur sg;
    private CentreBudgetaire centre;
    private Mission mission;

    @BeforeEach
    void setUp() {
        missionnaire = utilisateur(1);
        gestionnaireRh = utilisateur(2);
        drh = utilisateur(3);
        controleur = utilisateur(4);
        sg = utilisateur(5);
        centre = new CentreBudgetaire();
        centre.setId(51);
        centre.setCodeCentre("92210");

        mission = new Mission();
        mission.setId("MS00000007");
        mission.setMissionnaire(missionnaire);
        mission.setSaisiPar(gestionnaireRh);
        mission.setDestination("TULEAR, MADAGASCAR");
        mission.setStatut(EtapeMission.VALIDATION_DRH);

        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(mission));
        when(missionRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(verrouMission.verrouiller(anyString(), any())).thenAnswer(i -> missionRepo.findById(i.getArgument(0)).orElseThrow());
        when(validationRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(centreBudgetaireRepo.findById(51)).thenReturn(Optional.of(centre));
    }

    // ── Circuit complet ──────────────────────────────────────────────────────

    @Test
    void circuitDrhPuisControleurPuisSgEmetLOrdreDeMission() {
        when(compteurRepo.verrouiller(anyInt())).thenReturn(Optional.of(new CompteurOrdreMission(LocalDate.now().getYear(), 93)));

        service.approuver("MS00000007", null, drh, drhAuth, null, null, null);
        assertEquals(EtapeMission.VALIDATION_CG, mission.getStatut());
        verify(notificationService).aValider(mission);

        service.approuver("MS00000007", null, controleur, controleurAuth, "Budget disponible", 51, null);
        assertEquals(EtapeMission.VALIDATION_SG, mission.getStatut());
        assertSame(centre, mission.getCentreBudgetaire());

        service.approuver("MS00000007", null, sg, sgAuth, null, null, null);
        int annee = LocalDate.now().getYear();
        assertEquals(EtapeMission.EMISE, mission.getStatut());
        assertEquals(Mission.formaterNumero(94, annee), mission.getNumeroOm());   // suite de la numérotation papier
        assertEquals(94, mission.getSequenceOm());
        assertEquals(annee, mission.getAnneeOm());
        assertEquals(LocalDate.now(), mission.getDateOrdre());
        assertSame(sg, mission.getSignataire());
        assertTrue(mission.estEmise());
        verify(compteurRepo).creerSiAbsent(annee);
        verify(reglementService).creerAvance(mission);   // avance à payer par la Finance
        verify(compteurRepo).save(argThat(c -> c.getDernierNumero() == 94));
        verify(notificationService).decision(eq(mission), argThat(v -> v.getDecision() == Decision.APPROBATION));

        ArgumentCaptor<ValidationMission> journal = ArgumentCaptor.forClass(ValidationMission.class);
        verify(validationRepo, times(3)).save(journal.capture());
        assertEquals(List.of(EtapeMission.VALIDATION_DRH, EtapeMission.VALIDATION_CG, EtapeMission.VALIDATION_SG),
                journal.getAllValues().stream().map(ValidationMission::getEtape).toList());
    }

    // ── Droits ───────────────────────────────────────────────────────────────

    @Test
    void leRhCheckerValideALEtapeDrh() {
        assertTrue(MissionWorkflowService.peutDecider(mission, drh, drhAuth));
    }

    @Test
    void niLeRhMakerNiUnCollaborateurNiLeControleurNeValidentALEtapeDrh() {
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, rhMakerAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, collaborateurAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, controleur, controleurAuth));
        assertThrows(AccessDeniedException.class, () -> service.approuver("MS00000007", null, controleur, controleurAuth, null, null, null));
        assertEquals(EtapeMission.VALIDATION_DRH, mission.getStatut());
    }

    @Test
    void leDrhNeValidePasUneMissionQuIlASaisieNiLaSienne() {
        mission.setSaisiPar(drh);
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, drhAuth));
        assertThrows(AccessDeniedException.class, () -> service.approuver("MS00000007", null, drh, drhAuth, null, null, null));

        mission.setSaisiPar(gestionnaireRh);
        mission.setMissionnaire(drh);
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, drhAuth));
    }

    @Test
    void chaqueRoleDecideASonEtape() {
        mission.setStatut(EtapeMission.VALIDATION_CG);
        assertTrue(MissionWorkflowService.peutDecider(mission, controleur, controleurAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, drhAuth));

        mission.setStatut(EtapeMission.VALIDATION_SG);
        assertTrue(MissionWorkflowService.peutDecider(mission, sg, sgAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, controleur, controleurAuth));
    }

    @Test
    void laMissionDuSgEstValideeParLeDg() {
        Authentication dgAuth = auth("ROLE_DG");
        Utilisateur dg = utilisateur(6);
        Utilisateur autreSg = utilisateur(7);
        sg.getRoles().add(new Role("SG"));
        mission.setMissionnaire(sg);
        mission.setStatut(EtapeMission.VALIDATION_SG);

        assertEquals("DG", mission.roleRequis());
        assertEquals("D.G.", mission.valideur());
        assertEquals("Directeur Général", mission.fonctionSignataire());
        assertTrue(MissionWorkflowService.peutDecider(mission, dg, dgAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, sg, sgAuth));
        // Même un autre compte S.G. ne valide pas la mission du S.G.
        assertFalse(MissionWorkflowService.peutDecider(mission, autreSg, sgAuth));

        AccessDeniedException e = assertThrows(AccessDeniedException.class,
                () -> service.approuver("MS00000007", null, autreSg, sgAuth, null, null, null));
        assertTrue(e.getMessage().contains("D.G."));

        when(compteurRepo.verrouiller(anyInt())).thenReturn(Optional.of(new CompteurOrdreMission(LocalDate.now().getYear(), 93)));
        service.approuver("MS00000007", null, dg, dgAuth, null, null, null);
        assertEquals(EtapeMission.EMISE, mission.getStatut());
        assertSame(dg, mission.getSignataire());
    }

    @Test
    void leDgNeValidePasLesMissionsDesAutres() {
        Authentication dgAuth = auth("ROLE_DG");
        mission.setStatut(EtapeMission.VALIDATION_SG);
        assertEquals("SG", mission.roleRequis());
        assertEquals("Secrétaire Général", mission.fonctionSignataire());
        assertFalse(MissionWorkflowService.peutDecider(mission, utilisateur(6), dgAuth));
        assertTrue(MissionWorkflowService.peutDecider(mission, sg, sgAuth));
    }

    @Test
    void etapesATraiterSelonLesRoles() {
        assertEquals(List.of(EtapeMission.VALIDATION_SG), MissionWorkflowService.etapesATraiter(auth("ROLE_DG")));
        assertEquals(List.of(EtapeMission.VALIDATION_DRH, EtapeMission.REGULARISATION_DRH), MissionWorkflowService.etapesATraiter(drhAuth));
        assertEquals(List.of(EtapeMission.VALIDATION_CG), MissionWorkflowService.etapesATraiter(controleurAuth));
        assertEquals(List.of(EtapeMission.VALIDATION_SG), MissionWorkflowService.etapesATraiter(sgAuth));
        assertEquals(List.of(EtapeMission.PAYEE), MissionWorkflowService.etapesATraiter(rhMakerAuth));
        assertEquals(List.of(EtapeMission.EMISE, EtapeMission.SOLDE_A_REGLER, EtapeMission.ANNULEE),
                MissionWorkflowService.etapesATraiter(auth("ROLE_FINANCE")));
        assertTrue(MissionWorkflowService.etapesATraiter(collaborateurAuth).isEmpty());
    }

    // ── Contrôle de gestion ──────────────────────────────────────────────────

    @Test
    void leControleurNApprouvePasSansImputation() {
        mission.setStatut(EtapeMission.VALIDATION_CG);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.approuver("MS00000007", null, controleur, controleurAuth, null, null, null));
        assertTrue(e.getMessage().contains("imputation"));
        assertEquals(EtapeMission.VALIDATION_CG, mission.getStatut());
    }

    @Test
    void lImputationSaisieParLeRhSuffitAuControleur() {
        mission.setStatut(EtapeMission.VALIDATION_CG);
        mission.setCentreBudgetaire(centre);
        service.approuver("MS00000007", null, controleur, controleurAuth, null, null, null);
        assertEquals(EtapeMission.VALIDATION_SG, mission.getStatut());
    }

    // ── Refus et renvoi ──────────────────────────────────────────────────────

    @Test
    void refusAvecMotifObligatoire() {
        assertThrows(IllegalArgumentException.class, () -> service.refuser("MS00000007", null, drh, drhAuth, "  ", null));
        assertEquals(EtapeMission.VALIDATION_DRH, mission.getStatut());

        service.refuser("MS00000007", null, drh, drhAuth, "Mission non prioritaire", null);
        assertEquals(EtapeMission.REFUSEE, mission.getStatut());
        verify(notificationService).decision(eq(mission), argThat(v -> v.getDecision() == Decision.REFUS
                && "Mission non prioritaire".equals(v.getCommentaire())));
    }

    @Test
    void leDrhRenvoieAuRhMakerQuiRetrouveSonBrouillon() {
        mission.setDateSoumission(java.time.LocalDateTime.now());
        assertThrows(IllegalArgumentException.class, () -> service.renvoyer("MS00000007", null, drh, drhAuth, null, null));

        service.renvoyer("MS00000007", null, drh, drhAuth, "Corriger la date de retour", null);
        assertEquals(EtapeMission.BROUILLON, mission.getStatut());
        assertNull(mission.getDateSoumission());
        assertTrue(MissionService.peutModifier(mission, gestionnaireRh, rhMakerAuth));
        verify(notificationService).decision(eq(mission), argThat(v -> v.getDecision() == Decision.RENVOI));
    }

    @Test
    void seulLeDrhRenvoie() {
        mission.setStatut(EtapeMission.VALIDATION_CG);
        assertThrows(IllegalArgumentException.class, () -> service.renvoyer("MS00000007", null, controleur, controleurAuth, "À revoir", null));
    }

    @Test
    void uneMissionHorsValidationNeSeDecidePas() {
        mission.setStatut(EtapeMission.BROUILLON);
        assertThrows(IllegalArgumentException.class, () -> service.approuver("MS00000007", null, drh, drhAuth, null, null, null));
        mission.setStatut(EtapeMission.EMISE);
        assertThrows(IllegalArgumentException.class, () -> service.refuser("MS00000007", null, sg, sgAuth, "non", null));
    }

    // ── Décisions simultanées ────────────────────────────────────────────────

    @Test
    void chaqueDecisionVerrouilleLaMissionALEtapeVue() {
        EtapeMission vue = EtapeMission.VALIDATION_DRH;
        when(verrouMission.verrouiller("MS00000007", vue)).thenThrow(new IllegalArgumentException("déjà traitée"));

        assertThrows(IllegalArgumentException.class, () -> service.approuver("MS00000007", vue, drh, drhAuth, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.refuser("MS00000007", vue, drh, drhAuth, "Non", null));
        assertThrows(IllegalArgumentException.class, () -> service.renvoyer("MS00000007", vue, drh, drhAuth, "À revoir", null));

        verify(verrouMission, times(3)).verrouiller("MS00000007", vue);
        assertEquals(EtapeMission.VALIDATION_DRH, mission.getStatut());
        verify(missionRepo, never()).save(any());
        verifyNoInteractions(validationRepo, notificationService);
    }

    // ── Ordre de mission ─────────────────────────────────────────────────────

    @Test
    void numeroEtVilleDeLOrdreDeMission() {
        assertEquals("093/26", Mission.formaterNumero(93, 2026));
        assertEquals("001/27", Mission.formaterNumero(1, 2027));
        assertEquals("Tulear", mission.villeDestination());
        mission.setDestination("Fianarantsoa");
        assertEquals("Fianarantsoa", mission.villeDestination());
        mission.setDestination("SAINTE-MARIE, MADAGASCAR");
        assertEquals("Sainte-Marie", mission.villeDestination());
    }

    private static Utilisateur utilisateur(int id) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom("NOM" + id);
        return u;
    }

    private static Authentication auth(String... roles) {
        return new UsernamePasswordAuthenticationToken("u", "p",
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }

    // ── Intérim ──────────────────────────────────────────────────────────────

    private static Utilisateur avecRoles(int id, String... roles) {
        Utilisateur u = utilisateur(id);
        u.setRoles(java.util.Arrays.stream(roles).map(r -> {
            var role = new afg.achat.afgApprovAchat.model.utilisateur.Role();
            role.setRole(r);
            return role;
        }).collect(java.util.stream.Collectors.toSet()));
        return u;
    }

    @Test
    void lInterimaireDuDrhApprouveMaisPasLeControleEnsuite() {
        Utilisateur titulaire = avecRoles(10, "RH", "CHECKER");
        Utilisateur remplacant = utilisateur(11);
        when(interimService.titulairesRemplacesPar(remplacant)).thenReturn(List.of(titulaire, avecRoles(12, "CONTROLEUR")));

        assertTrue(service.consulteParInterim(mission, remplacant, collaborateurAuth));
        assertTrue(service.etapesATraiter(remplacant, collaborateurAuth).containsAll(
                List.of(EtapeMission.VALIDATION_DRH, EtapeMission.VALIDATION_CG, EtapeMission.REGULARISATION_DRH)));
        assertThrows(IllegalArgumentException.class,
                () -> service.approuver("MS00000007", null, remplacant, collaborateurAuth, null, null, null));
        service.approuver("MS00000007", null, remplacant, collaborateurAuth, null, null, 10);

        ArgumentCaptor<ValidationMission> v = ArgumentCaptor.forClass(ValidationMission.class);
        verify(validationRepo).save(v.capture());
        assertSame(titulaire, v.getValue().getTitulaire());

        // Étape suivante, au nom d'une autre personne : refusée
        when(validationRepo.historique("MS00000007")).thenReturn(List.of(v.getValue()));
        assertEquals(EtapeMission.VALIDATION_CG, mission.getStatut());
        assertThrows(AccessDeniedException.class,
                () -> service.approuver("MS00000007", null, remplacant, collaborateurAuth, null, 51, 12));
    }

    @Test
    void lePaiementEtLaSaisieNeSeTransmettentPas() {
        Utilisateur remplacant = utilisateur(11);
        when(interimService.titulairesRemplacesPar(remplacant)).thenReturn(List.of(avecRoles(10, "RH", "MAKER"), avecRoles(12, "FINANCE", "MAKER")));
        assertTrue(service.etapesATraiter(remplacant, collaborateurAuth).isEmpty());
        mission.setStatut(EtapeMission.EMISE);
        assertFalse(service.droits(mission, remplacant, collaborateurAuth).autorise());
        assertFalse(service.consulteParInterim(mission, remplacant, collaborateurAuth));
    }

    @Test
    void leDecompteResteValidableParLInterimaireQuiAValideLaMission() {
        Utilisateur titulaire = avecRoles(10, "RH", "CHECKER");
        Utilisateur remplacant = utilisateur(11);
        when(interimService.titulairesRemplacesPar(remplacant)).thenReturn(List.of(titulaire));
        when(validationRepo.historique("MS00000007")).thenReturn(List.of(
                new ValidationMission(mission, EtapeMission.VALIDATION_DRH, Decision.APPROBATION, remplacant, titulaire, null)));
        mission.setStatut(EtapeMission.REGULARISATION_DRH);
        mission.setRegularisePar(gestionnaireRh);
        assertTrue(service.droits(mission, remplacant, collaborateurAuth).autorise());
    }
}
