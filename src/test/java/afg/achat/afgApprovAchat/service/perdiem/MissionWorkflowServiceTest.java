package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.CentreBudgetaire;
import afg.achat.afgApprovAchat.model.perdiem.CompteurOrdreMission;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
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
        mission.setId(7);
        mission.setMissionnaire(missionnaire);
        mission.setSaisiPar(gestionnaireRh);
        mission.setDestination("TULEAR, MADAGASCAR");
        mission.setStatut(EtapeMission.VALIDATION_DRH);

        when(missionRepo.findById(7)).thenReturn(Optional.of(mission));
        when(missionRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(verrouMission.verrouiller(anyInt(), any())).thenAnswer(i -> missionRepo.findById(i.getArgument(0)).orElseThrow());
        when(validationRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(centreBudgetaireRepo.findById(51)).thenReturn(Optional.of(centre));
    }

    // ── Circuit complet ──────────────────────────────────────────────────────

    @Test
    void circuitDrhPuisControleurPuisSgEmetLOrdreDeMission() {
        when(compteurRepo.verrouiller(anyInt())).thenReturn(Optional.of(new CompteurOrdreMission(LocalDate.now().getYear(), 93)));

        service.approuver(7, null, drh, drhAuth, null, null);
        assertEquals(EtapeMission.VALIDATION_CG, mission.getStatut());
        verify(notificationService).aValider(mission);

        service.approuver(7, null, controleur, controleurAuth, "Budget disponible", 51);
        assertEquals(EtapeMission.VALIDATION_SG, mission.getStatut());
        assertSame(centre, mission.getCentreBudgetaire());

        service.approuver(7, null, sg, sgAuth, null, null);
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
        assertTrue(MissionWorkflowService.peutRenvoyer(mission, drh, drhAuth));
    }

    @Test
    void niLeRhMakerNiUnCollaborateurNiLeControleurNeValidentALEtapeDrh() {
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, rhMakerAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, collaborateurAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, controleur, controleurAuth));
        assertThrows(AccessDeniedException.class, () -> service.approuver(7, null, controleur, controleurAuth, null, null));
        assertEquals(EtapeMission.VALIDATION_DRH, mission.getStatut());
    }

    @Test
    void leDrhNeValidePasUneMissionQuIlASaisieNiLaSienne() {
        mission.setSaisiPar(drh);
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, drhAuth));
        assertThrows(AccessDeniedException.class, () -> service.approuver(7, null, drh, drhAuth, null, null));

        mission.setSaisiPar(gestionnaireRh);
        mission.setMissionnaire(drh);
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, drhAuth));
    }

    @Test
    void chaqueRoleDecideASonEtape() {
        mission.setStatut(EtapeMission.VALIDATION_CG);
        assertTrue(MissionWorkflowService.peutDecider(mission, controleur, controleurAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, drh, drhAuth));
        assertFalse(MissionWorkflowService.peutRenvoyer(mission, controleur, controleurAuth));

        mission.setStatut(EtapeMission.VALIDATION_SG);
        assertTrue(MissionWorkflowService.peutDecider(mission, sg, sgAuth));
        assertFalse(MissionWorkflowService.peutDecider(mission, controleur, controleurAuth));
    }

    @Test
    void etapesATraiterSelonLesRoles() {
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
                () -> service.approuver(7, null, controleur, controleurAuth, null, null));
        assertTrue(e.getMessage().contains("imputation"));
        assertEquals(EtapeMission.VALIDATION_CG, mission.getStatut());
    }

    @Test
    void lImputationSaisieParLeRhSuffitAuControleur() {
        mission.setStatut(EtapeMission.VALIDATION_CG);
        mission.setCentreBudgetaire(centre);
        service.approuver(7, null, controleur, controleurAuth, null, null);
        assertEquals(EtapeMission.VALIDATION_SG, mission.getStatut());
    }

    // ── Refus et renvoi ──────────────────────────────────────────────────────

    @Test
    void refusAvecMotifObligatoire() {
        assertThrows(IllegalArgumentException.class, () -> service.refuser(7, null, drh, drhAuth, "  "));
        assertEquals(EtapeMission.VALIDATION_DRH, mission.getStatut());

        service.refuser(7, null, drh, drhAuth, "Mission non prioritaire");
        assertEquals(EtapeMission.REFUSEE, mission.getStatut());
        verify(notificationService).decision(eq(mission), argThat(v -> v.getDecision() == Decision.REFUS
                && "Mission non prioritaire".equals(v.getCommentaire())));
    }

    @Test
    void leDrhRenvoieAuRhMakerQuiRetrouveSonBrouillon() {
        mission.setDateSoumission(java.time.LocalDateTime.now());
        assertThrows(IllegalArgumentException.class, () -> service.renvoyer(7, null, drh, drhAuth, null));

        service.renvoyer(7, null, drh, drhAuth, "Corriger la date de retour");
        assertEquals(EtapeMission.BROUILLON, mission.getStatut());
        assertNull(mission.getDateSoumission());
        assertTrue(MissionService.peutModifier(mission, gestionnaireRh, rhMakerAuth));
        verify(notificationService).decision(eq(mission), argThat(v -> v.getDecision() == Decision.RENVOI));
    }

    @Test
    void seulLeDrhRenvoie() {
        mission.setStatut(EtapeMission.VALIDATION_CG);
        assertThrows(IllegalArgumentException.class, () -> service.renvoyer(7, null, controleur, controleurAuth, "À revoir"));
    }

    @Test
    void uneMissionHorsValidationNeSeDecidePas() {
        mission.setStatut(EtapeMission.BROUILLON);
        assertThrows(IllegalArgumentException.class, () -> service.approuver(7, null, drh, drhAuth, null, null));
        mission.setStatut(EtapeMission.EMISE);
        assertThrows(IllegalArgumentException.class, () -> service.refuser(7, null, sg, sgAuth, "non"));
    }

    // ── Décisions simultanées ────────────────────────────────────────────────

    @Test
    void chaqueDecisionVerrouilleLaMissionALEtapeVue() {
        EtapeMission vue = EtapeMission.VALIDATION_DRH;
        when(verrouMission.verrouiller(7, vue)).thenThrow(new IllegalArgumentException("déjà traitée"));

        assertThrows(IllegalArgumentException.class, () -> service.approuver(7, vue, drh, drhAuth, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.refuser(7, vue, drh, drhAuth, "Non"));
        assertThrows(IllegalArgumentException.class, () -> service.renvoyer(7, vue, drh, drhAuth, "À revoir"));

        verify(verrouMission, times(3)).verrouiller(7, vue);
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
}
