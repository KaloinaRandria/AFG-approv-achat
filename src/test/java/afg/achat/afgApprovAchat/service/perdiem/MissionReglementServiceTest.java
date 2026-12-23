package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.PaiementMission;
import afg.achat.afgApprovAchat.model.perdiem.PaiementMission.ModeReglement;
import afg.achat.afgApprovAchat.model.perdiem.PaiementMission.Type;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.PaiementMissionRepo;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MissionReglementServiceTest {

    @Mock MissionRepo missionRepo;
    @Mock PaiementMissionRepo paiementRepo;
    @Mock ValidationMissionRepo validationRepo;
    @Mock MissionNotificationService notificationService;
    @Mock VerrouMission verrouMission;
    @Mock afg.achat.afgApprovAchat.service.interim.InterimService interimService;

    @InjectMocks MissionReglementService service;

    private final Authentication financeAuth = auth("ROLE_FINANCE");
    private final Authentication financeConsultAuth = auth("ROLE_FINANCE_CONSULT");
    private final Authentication rhMakerAuth = auth("ROLE_RH", "ROLE_MAKER");
    private final Authentication drhAuth = auth("ROLE_RH", "ROLE_CHECKER");

    private Utilisateur missionnaire;
    private Utilisateur gestionnaireRh;
    private Utilisateur drh;
    private Utilisateur financier;
    private Devise mga;
    private Mission mission;
    /** Paiements « enregistrés » de la mission. */
    private final List<PaiementMission> paiements = new ArrayList<>();

    private static final LocalDate AUJOURDHUI = LocalDate.now();
    /** Mission de 3 jours, partie il y a 10 jours, à 150 000 MGA par jour. */
    private static final LocalDate DEPART = AUJOURDHUI.minusDays(10);
    private static final LocalDate RETOUR = DEPART.plusDays(2);

    @BeforeEach
    void setUp() {
        missionnaire = utilisateur(1);
        gestionnaireRh = utilisateur(2);
        drh = utilisateur(3);
        financier = utilisateur(4);
        mga = new Devise();
        mga.setId(1);
        mga.setAcronyme("MGA");

        mission = new Mission();
        mission.setId("MS00000007");
        mission.setMissionnaire(missionnaire);
        mission.setSaisiPar(gestionnaireRh);
        mission.setNumeroOm("001/26");
        mission.setDestination("TULEAR, MADAGASCAR");
        mission.setDateDepartAller(DEPART);
        mission.setDateArriveeAller(DEPART);
        mission.setDateDepartRetour(RETOUR);
        mission.setDateArriveeRetour(RETOUR);
        mission.setTauxJournalier(new BigDecimal("150000.00"));
        mission.setNbJours(3);
        mission.setMontantPerDiem(new BigDecimal("450000.00"));
        mission.setDevise(mga);
        mission.setStatut(EtapeMission.EMISE);

        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(mission));
        when(missionRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(verrouMission.verrouiller(anyString(), any())).thenAnswer(i -> missionRepo.findById(i.getArgument(0)).orElseThrow());
        when(validationRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(paiementRepo.save(any())).thenAnswer(i -> {
            PaiementMission p = i.getArgument(0);
            if (!paiements.contains(p)) paiements.add(p);
            return p;
        });
        when(paiementRepo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(paiementRepo.deLaMission("MS00000007")).thenAnswer(i -> List.copyOf(paiements));
        when(paiementRepo.enAttente("MS00000007")).thenAnswer(i -> paiements.stream().filter(PaiementMission::estARegler).findFirst());
    }

    // ── Actions simultanées ──────────────────────────────────────────────────

    @Test
    void chaqueActionVerrouilleLaMissionALEtapeVue() {
        EtapeMission vue = EtapeMission.EMISE;
        when(verrouMission.verrouiller("MS00000007", vue)).thenThrow(new IllegalArgumentException("déjà traitée"));

        assertThrows(IllegalArgumentException.class,
                () -> service.regler("MS00000007", vue, financier, financeAuth, ModeReglement.VIREMENT, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.saisirDecompte("MS00000007", vue, gestionnaireRh, rhMakerAuth, DEPART, RETOUR, null));
        assertThrows(IllegalArgumentException.class, () -> service.validerDecompte("MS00000007", vue, drh, drhAuth, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.renvoyerDecompte("MS00000007", vue, drh, drhAuth, "À revoir", null));
        assertThrows(IllegalArgumentException.class, () -> service.annuler("MS00000007", vue, gestionnaireRh, rhMakerAuth, "Reportée"));

        verify(verrouMission, times(5)).verrouiller("MS00000007", vue);
        verify(missionRepo, never()).save(any());
        verifyNoInteractions(paiementRepo, validationRepo, notificationService);
    }

    // ── Avance ───────────────────────────────────────────────────────────────

    @Test
    void lAvanceEstLePerDiemComplet() {
        PaiementMission avance = service.creerAvance(mission);
        assertEquals(Type.AVANCE, avance.getType());
        assertEquals(new BigDecimal("450000.00"), avance.getMontant());
        assertSame(mga, avance.getDevise());
        assertTrue(avance.estARegler());
    }

    @Test
    void laFinancePaieLAvanceEtLaMissionPasseAPayee() {
        service.creerAvance(mission);

        service.regler("MS00000007", null, financier, financeAuth, ModeReglement.VIREMENT, " VIR-123 ", AUJOURDHUI, null);

        PaiementMission avance = paiements.get(0);
        assertEquals(PaiementMission.Statut.REGLE, avance.getStatut());
        assertEquals(ModeReglement.VIREMENT, avance.getModeReglement());
        assertEquals("VIR-123", avance.getReference());
        assertSame(financier, avance.getReglePar());
        assertEquals(EtapeMission.PAYEE, mission.getStatut());
        verify(notificationService).decision(eq(mission), argThat(v -> v.getDecision() == Decision.PAIEMENT));
    }

    @Test
    void reglementReserveALaFinanceAvecUnModeEtSansDateFuture() {
        service.creerAvance(mission);
        assertThrows(AccessDeniedException.class,
                () -> service.regler("MS00000007", null, gestionnaireRh, rhMakerAuth, ModeReglement.VIREMENT, null, null, null));
        assertThrows(AccessDeniedException.class,
                () -> service.regler("MS00000007", null, financier, financeConsultAuth, ModeReglement.VIREMENT, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.regler("MS00000007", null, financier, financeAuth, null, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.regler("MS00000007", null, financier, financeAuth, ModeReglement.ESPECES, null, AUJOURDHUI.plusDays(1), null));
        assertEquals(EtapeMission.EMISE, mission.getStatut());
    }

    @Test
    void laFinanceNePaiePasSaPropreMission() {
        service.creerAvance(mission);
        mission.setMissionnaire(financier);
        assertFalse(MissionReglementService.peutRegler(mission, financier, financeAuth));
        assertThrows(AccessDeniedException.class,
                () -> service.regler("MS00000007", null, financier, financeAuth, ModeReglement.VIREMENT, null, null, null));
    }

    // ── Décompte de retour ───────────────────────────────────────────────────

    @Test
    void decompteConformeClotureLaMission() {
        avancePayee();

        service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, RETOUR, null);

        assertEquals(EtapeMission.CLOTUREE, mission.getStatut());
        assertEquals(3, mission.getNbJoursReels());
        assertEquals(0, mission.ecartRegularisation().signum());
        assertSame(gestionnaireRh, mission.getRegularisePar());
        verify(notificationService, never()).aValider(any());
    }

    @Test
    void missionProlongeeComplementApresValidationDuDrhPuisReglementFinance() {
        avancePayee();

        service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, RETOUR.plusDays(1), "Prolongation d'un jour");
        assertEquals(EtapeMission.REGULARISATION_DRH, mission.getStatut());
        assertEquals(new BigDecimal("600000.00"), mission.getMontantReel());
        assertEquals(new BigDecimal("150000.00"), mission.ecartRegularisation());
        verify(notificationService).aValider(mission);

        service.validerDecompte("MS00000007", null, drh, drhAuth, null, null);
        assertEquals(EtapeMission.SOLDE_A_REGLER, mission.getStatut());
        PaiementMission complement = paiements.get(1);
        assertEquals(Type.COMPLEMENT, complement.getType());
        assertEquals(new BigDecimal("150000.00"), complement.getMontant());

        service.regler("MS00000007", null, financier, financeAuth, ModeReglement.ESPECES, null, AUJOURDHUI, null);
        assertEquals(EtapeMission.CLOTUREE, mission.getStatut());
    }

    @Test
    void missionEcourteeTropPercuAReverser() {
        avancePayee();
        LocalDate retourAnticipe = DEPART.plusDays(1);   // 2 jours au lieu de 3

        service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, retourAnticipe, "Retour anticipé");
        service.validerDecompte("MS00000007", null, drh, drhAuth, null, null);

        PaiementMission reversement = paiements.get(1);
        assertEquals(Type.REVERSEMENT, reversement.getType());
        assertEquals(new BigDecimal("150000.00"), reversement.getMontant());
        assertFalse(reversement.getType().estUnVersement());
    }

    @Test
    void unEcartSansExplicationEstRefuse() {
        avancePayee();
        assertThrows(IllegalArgumentException.class,
                () -> service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, RETOUR.plusDays(1), "  "));
        assertEquals(EtapeMission.PAYEE, mission.getStatut());
    }

    @Test
    void decompteImpossibleAvantLeDepartOuAvecUnRetourFutur() {
        avancePayee();
        mission.setDateDepartAller(AUJOURDHUI.plusDays(2));
        assertFalse(MissionReglementService.peutRegulariser(mission, gestionnaireRh, rhMakerAuth, AUJOURDHUI));
        assertThrows(IllegalArgumentException.class,
                () -> service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, RETOUR, null));

        mission.setDateDepartAller(DEPART);
        assertThrows(IllegalArgumentException.class,
                () -> service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, AUJOURDHUI.plusDays(1), "x"));
    }

    @Test
    void seulUnRhMakerSaisitLeDecompte() {
        avancePayee();
        assertThrows(AccessDeniedException.class,
                () -> service.saisirDecompte("MS00000007", null, drh, drhAuth, DEPART, RETOUR, null));
    }

    @Test
    void leDrhRenvoieLeDecompteAuRhMaker() {
        avancePayee();
        service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, RETOUR.plusDays(1), "Prolongation");

        assertThrows(IllegalArgumentException.class, () -> service.renvoyerDecompte("MS00000007", null, drh, drhAuth, null, null));
        service.renvoyerDecompte("MS00000007", null, drh, drhAuth, "Joindre l'attestation de présence", null);

        assertEquals(EtapeMission.PAYEE, mission.getStatut());
        verify(notificationService).decision(eq(mission), argThat(v -> v.getDecision() == Decision.RENVOI));
    }

    @Test
    void leDrhNeValidePasUnDecomptequIlASaisiNiSaPropreMission() {
        avancePayee();
        service.saisirDecompte("MS00000007", null, gestionnaireRh, rhMakerAuth, DEPART, RETOUR.plusDays(1), "Prolongation");

        mission.setRegularisePar(drh);
        assertFalse(MissionReglementService.peutValiderDecompte(mission, drh, drhAuth));
        assertThrows(AccessDeniedException.class, () -> service.validerDecompte("MS00000007", null, drh, drhAuth, null, null));

        mission.setRegularisePar(gestionnaireRh);
        mission.setMissionnaire(drh);
        assertFalse(MissionReglementService.peutValiderDecompte(mission, drh, drhAuth));
        assertFalse(MissionReglementService.peutValiderDecompte(mission, gestionnaireRh, rhMakerAuth));
    }

    // ── Annulation ───────────────────────────────────────────────────────────

    @Test
    void annulationAvantPaiementAnnuleLAvance() {
        service.creerAvance(mission);

        service.annuler("MS00000007", null, gestionnaireRh, rhMakerAuth, "Mission reportée");

        assertEquals(EtapeMission.ANNULEE, mission.getStatut());
        assertEquals("Mission reportée", mission.getMotifAnnulation());
        assertEquals(PaiementMission.Statut.ANNULE, paiements.get(0).getStatut());
        assertEquals(1, paiements.size());
        assertFalse(mission.estEmise());   // l'OM n'est plus imprimable
        assertEquals("001/26", mission.getNumeroOm());   // le numéro reste attribué
        verify(notificationService, never()).reversementARegler(any());
    }

    @Test
    void annulationApresPaiementCreeUnReversementQueLaFinanceEnregistre() {
        avancePayee();

        service.annuler("MS00000007", null, gestionnaireRh, rhMakerAuth, "Mission annulée par la direction");

        assertEquals(EtapeMission.ANNULEE, mission.getStatut());
        PaiementMission reversement = paiements.get(1);
        assertEquals(Type.REVERSEMENT, reversement.getType());
        assertEquals(new BigDecimal("450000.00"), reversement.getMontant());
        verify(notificationService).reversementARegler(mission);

        assertTrue(MissionReglementService.peutRegler(mission, financier, financeAuth));
        service.regler("MS00000007", null, financier, financeAuth, ModeReglement.VIREMENT, "REMB-1", AUJOURDHUI, null);
        assertEquals(PaiementMission.Statut.REGLE, reversement.getStatut());
        assertEquals(EtapeMission.ANNULEE, mission.getStatut());
    }

    @Test
    void annulationAvecMotifParUnRhMakerAvantLeDecompte() {
        service.creerAvance(mission);
        assertThrows(IllegalArgumentException.class, () -> service.annuler("MS00000007", null, gestionnaireRh, rhMakerAuth, " "));
        assertThrows(AccessDeniedException.class, () -> service.annuler("MS00000007", null, drh, drhAuth, "x"));

        mission.setStatut(EtapeMission.REGULARISATION_DRH);
        assertThrows(IllegalArgumentException.class, () -> service.annuler("MS00000007", null, gestionnaireRh, rhMakerAuth, "x"));
    }

    // ── Outils ───────────────────────────────────────────────────────────────

    /** Avance créée puis payée par la Finance : mission PAYEE. */
    private void avancePayee() {
        service.creerAvance(mission);
        service.regler("MS00000007", null, financier, financeAuth, ModeReglement.VIREMENT, "VIR-1", AUJOURDHUI, null);
        clearInvocations(notificationService);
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
