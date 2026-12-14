package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.BaremePerDiem;
import afg.achat.afgApprovAchat.model.perdiem.CategoriePersonnel;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.PosteCategoriePersonnel;
import afg.achat.afgApprovAchat.model.perdiem.ZoneMission;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.Transport;
import afg.achat.afgApprovAchat.model.utilisateur.Poste;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.CentreBudgetaireRepo;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.PosteCategoriePersonnelRepo;
import afg.achat.afgApprovAchat.repository.util.TransportRepo;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MissionServiceTest {

    @Mock MissionRepo missionRepo;
    @Mock BaremePerDiemService baremeService;
    @Mock ReferentielMissionService referentielService;
    @Mock PosteCategoriePersonnelRepo posteCategorieRepo;
    @Mock TransportRepo transportRepo;
    @Mock CentreBudgetaireRepo centreBudgetaireRepo;
    @Mock UtilisateurService utilisateurService;
    @Mock afg.achat.afgApprovAchat.repository.perdiem.ValidationMissionRepo validationRepo;
    @Mock MissionNotificationService notificationService;
    @Mock VerrouMission verrouMission;
    @Mock afg.achat.afgApprovAchat.service.util.IdGenerator idGenerator;

    @InjectMocks MissionService service;

    private final Authentication collaborateurAuth = auth("ROLE_USER");
    private final Authentication rhSeulAuth = auth("ROLE_RH");
    private final Authentication rhCheckerAuth = auth("ROLE_RH", "ROLE_CHECKER");
    private final Authentication rhMakerAuth = auth("ROLE_RH", "ROLE_MAKER");
    private final Authentication adminAuth = auth("ROLE_ADMIN");

    private Utilisateur collaborateur;
    private Utilisateur collegue;
    private Utilisateur gestionnaireRh;
    private Utilisateur autreGestionnaireRh;
    private CategoriePersonnel cadreMoyen;
    private CategoriePersonnel nonCadre;
    private ZoneMission madagascar;
    private Transport avion;
    private Devise mga;
    private BaremePerDiem taux150000;

    private static final LocalDate DEPART = LocalDate.of(2026, 10, 25);
    private static final LocalDate RETOUR = LocalDate.of(2026, 10, 27);

    @BeforeEach
    void setUp() {
        when(idGenerator.generateId(Mission.PREFIXE_ID, Mission.SEQUENCE_ID)).thenReturn("MS00000001");
        collaborateur = utilisateur(1, poste(100, "Chef de service Logistique   "));
        collegue = utilisateur(2, poste(200, "Agent"));
        gestionnaireRh = utilisateur(3, poste(300, "Gestionnaire RH"));
        autreGestionnaireRh = utilisateur(4, poste(300, "Gestionnaire RH"));
        cadreMoyen = new CategoriePersonnel(6, "CADRE_MOYEN", "Cadre moyen", 3, true);
        nonCadre = new CategoriePersonnel(2, "NON_CADRE", "Non cadre", 4, true);
        madagascar = new ZoneMission(1, "MADAGASCAR", "Madagascar", false, 1, true);
        avion = new Transport("Avion");
        avion.setId(1);
        mga = new Devise();
        mga.setId(1);
        mga.setAcronyme("MGA");
        taux150000 = bareme(50, cadreMoyen, new BigDecimal("150000.00"));

        when(posteCategorieRepo.findById(100)).thenReturn(Optional.of(new PosteCategoriePersonnel(100, cadreMoyen)));
        when(posteCategorieRepo.findById(200)).thenReturn(Optional.of(new PosteCategoriePersonnel(200, nonCadre)));
        when(referentielService.zone(1)).thenReturn(madagascar);
        when(referentielService.categorie(6)).thenReturn(cadreMoyen);
        when(referentielService.categorie(2)).thenReturn(nonCadre);
        when(transportRepo.findById(1)).thenReturn(Optional.of(avion));
        when(utilisateurService.getUtilisateurById(1)).thenReturn(collaborateur);
        when(utilisateurService.getUtilisateurById(2)).thenReturn(collegue);
        when(baremeService.tauxApplicable(eq(6), eq(1), any())).thenReturn(Optional.of(taux150000));
        when(missionRepo.findChevauchements(anyInt(), any(), any(), any(), any())).thenReturn(List.of());
        when(missionRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(verrouMission.verrouiller(anyString(), any())).thenAnswer(i -> missionRepo.findById(i.getArgument(0)).orElseThrow());
    }

    // ── Droit de saisie : RH MAKER seulement ─────────────────────────────────

    @Test
    void seulLeRhMakerOuLAdministrateurSaisit() {
        assertTrue(MissionService.peutSaisir(rhMakerAuth));
        assertTrue(MissionService.peutSaisir(adminAuth));
        assertFalse(MissionService.peutSaisir(collaborateurAuth));
        assertFalse(MissionService.peutSaisir(rhSeulAuth));
        assertFalse(MissionService.peutSaisir(rhCheckerAuth));
    }

    @Test
    void unCollaborateurNeSaisitPasSaPropreMission() {
        assertThrows(AccessDeniedException.class,
                () -> service.enregistrerBrouillon(null, saisie(1, null), collaborateur, collaborateurAuth));
        verify(missionRepo, never()).save(any());
    }

    @Test
    void niLeDrhNiUnRhSansMakerNeSaisissent() {
        assertThrows(AccessDeniedException.class,
                () -> service.enregistrerBrouillon(null, saisie(1, null), gestionnaireRh, rhSeulAuth));
        assertThrows(AccessDeniedException.class,
                () -> service.enregistrerBrouillon(null, saisie(1, null), gestionnaireRh, rhCheckerAuth));
    }

    @Test
    void lApercuDuCalculEstReserveAuRhMaker() {
        assertThrows(AccessDeniedException.class,
                () -> service.apercu(1, null, 1, DEPART, RETOUR, collaborateur, collaborateurAuth));
        assertEquals(new BigDecimal("450000.00"),
                service.apercu(1, null, 1, DEPART, RETOUR, gestionnaireRh, rhMakerAuth).montant());
    }

    // ── Saisie du brouillon ──────────────────────────────────────────────────

    @Test
    void leRhMakerSaisitUneMissionCalculeeCommeLOrdre093_26() {
        Mission m = service.enregistrerBrouillon(null, saisie(1, null), gestionnaireRh, rhMakerAuth);

        assertEquals("MS00000001", m.getId());
        assertEquals(EtapeMission.BROUILLON, m.getStatut());
        assertSame(collaborateur, m.getMissionnaire());
        assertSame(gestionnaireRh, m.getSaisiPar());
        assertEquals("Chef de service Logistique", m.getFonctionMissionnaire());
        assertSame(cadreMoyen, m.getCategorie());   // proposée depuis le poste
        assertEquals(3, m.getNbJours());
        assertEquals(new BigDecimal("150000.00"), m.getTauxJournalier());
        assertEquals(new BigDecimal("450000.00"), m.getMontantPerDiem());
        assertSame(mga, m.getDevise());
        assertSame(taux150000, m.getBareme());
        assertEquals(Mission.VILLE_DEPART_PAR_DEFAUT, m.getVilleDepart());
        assertEquals("TULEAR, MADAGASCAR", m.getDestination());
        assertNotNull(m.getDateCreation());
    }

    @Test
    void leRhMakerChoisitUneAutreCategorieQueCelleDuPoste() {
        Mission m = service.enregistrerBrouillon(null, saisie(2, 6), gestionnaireRh, rhMakerAuth);

        assertSame(collegue, m.getMissionnaire());
        assertEquals("Agent", m.getFonctionMissionnaire());
        assertSame(cadreMoyen, m.getCategorie());   // et non « Non cadre » proposé par le poste
        assertEquals(new BigDecimal("450000.00"), m.getMontantPerDiem());
    }

    @Test
    void sansChoixLaCategorieEstCelleDuPoste() {
        Mission m = service.enregistrerBrouillon(null, saisie(2, null), gestionnaireRh, rhMakerAuth);
        assertSame(nonCadre, m.getCategorie());
    }

    @Test
    void leMissionnaireEstObligatoire() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerBrouillon(null, saisie(null, null), gestionnaireRh, rhMakerAuth));
        assertTrue(e.getMessage().contains("missionnaire"));
    }

    @Test
    void categorieProposeeIgnoreUneCategorieDesactivee() {
        cadreMoyen.setActif(false);
        assertNull(service.categorieProposee(collaborateur));
    }

    // ── Contrôles ────────────────────────────────────────────────────────────

    @Test
    void datesDansLeDesordreRefusees() {
        MissionService.Saisie s = new MissionService.Saisie(1, afg.achat.afgApprovAchat.model.perdiem.Civilite.MADAME, null, null, "TULEAR", 1, "Objet",
                RETOUR, DEPART, DEPART, RETOUR, 1, null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerBrouillon(null, s, gestionnaireRh, rhMakerAuth));
        assertTrue(e.getMessage().contains("aller"));
        verify(missionRepo, never()).save(any());
    }

    @Test
    void champObligatoireManquantRefuse() {
        MissionService.Saisie s = new MissionService.Saisie(1, afg.achat.afgApprovAchat.model.perdiem.Civilite.MADAME, null, null, "  ", 1, "Objet",
                DEPART, DEPART, RETOUR, RETOUR, 1, null);
        assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerBrouillon(null, s, gestionnaireRh, rhMakerAuth));
    }

    @Test
    void chevauchementRefuse() {
        Mission autre = mission(9, collaborateur, EtapeMission.VALIDATION_DRH);
        when(missionRepo.findChevauchements(eq(1), eq("MS00000001"), eq(DEPART), eq(RETOUR), any())).thenReturn(List.of(autre));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerBrouillon(null, saisie(1, null), gestionnaireRh, rhMakerAuth));
        assertTrue(e.getMessage().contains("chevauchent"));
    }

    @Test
    void leChevauchementIgnoreLesMissionsRefuseesEtAnnulees() {
        service.enregistrerBrouillon(null, saisie(1, null), gestionnaireRh, rhMakerAuth);
        verify(missionRepo).findChevauchements(eq(1), eq("MS00000001"), eq(DEPART), eq(RETOUR),
                argThat(exclus -> exclus.contains(EtapeMission.REFUSEE) && exclus.contains(EtapeMission.ANNULEE)
                        && !exclus.contains(EtapeMission.VALIDATION_DRH)));
    }

    // ── Calcul ───────────────────────────────────────────────────────────────

    @Test
    void leTauxEstCeluiDeLaDateDeDepart() {
        service.enregistrerBrouillon(null, saisie(1, null), gestionnaireRh, rhMakerAuth);
        verify(baremeService).tauxApplicable(6, 1, DEPART);
    }

    @Test
    void unNouveauTauxNeChangePasUneMissionSoumise() {
        Mission m = brouillon();
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));
        service.soumettre("MS00000007", gestionnaireRh, rhMakerAuth);
        assertEquals(new BigDecimal("450000.00"), m.getMontantPerDiem());

        // Revalorisation validée ensuite : la mission soumise n'est plus recalculée
        when(baremeService.tauxApplicable(eq(6), eq(1), any()))
                .thenReturn(Optional.of(bareme(51, cadreMoyen, new BigDecimal("200000.00"))));
        assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerBrouillon("MS00000007", saisie(1, null), gestionnaireRh, rhMakerAuth));
        assertEquals(new BigDecimal("450000.00"), m.getMontantPerDiem());
    }

    @Test
    void sansTauxLeCalculEstVideAvecLaRaison() {
        when(baremeService.tauxApplicable(eq(6), eq(1), any())).thenReturn(Optional.empty());
        Mission m = service.enregistrerBrouillon(null, saisie(1, null), gestionnaireRh, rhMakerAuth);

        assertEquals(3, m.getNbJours());
        assertNull(m.getMontantPerDiem());
        assertFalse(m.estCalculee());
        MissionService.Calcul c = service.calculer(cadreMoyen, madagascar, DEPART, RETOUR);
        assertTrue(c.raison().contains("Aucun taux validé"));
    }

    // ── Soumission, modification, suppression ────────────────────────────────

    @Test
    void lAuteurSoumetSonBrouillonAuDrh() {
        Mission m = brouillon();
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));

        service.soumettre("MS00000007", gestionnaireRh, rhMakerAuth);

        assertEquals(EtapeMission.VALIDATION_DRH, m.getStatut());
        assertNotNull(m.getDateSoumission());
        assertEquals(new BigDecimal("450000.00"), m.getMontantPerDiem());
        // Soumission journalisée et DRH prévenu
        verify(validationRepo).save(argThat(v -> v.getDecision() == afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision.SOUMISSION
                && v.getActeur() == gestionnaireRh));
        verify(notificationService).aValider(m);
    }

    @Test
    void laCiviliteEstObligatoire() {
        MissionService.Saisie s = new MissionService.Saisie(1, null, null, null, "TULEAR", 1, "Objet",
                DEPART, DEPART, RETOUR, RETOUR, 1, null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerBrouillon(null, s, gestionnaireRh, rhMakerAuth));
        assertTrue(e.getMessage().contains("civilité"));
    }

    @Test
    void soumissionSansCategorieRefusee() {
        Mission m = brouillon();
        m.setCategorie(null);
        when(posteCategorieRepo.findById(100)).thenReturn(Optional.empty());
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.soumettre("MS00000007", gestionnaireRh, rhMakerAuth));
        assertTrue(e.getMessage().contains("per diem non calculé"));
        verify(missionRepo, never()).save(any());
    }

    @Test
    void soumissionSansTauxValideRefusee() {
        Mission m = brouillon();
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));
        when(baremeService.tauxApplicable(eq(6), eq(1), any())).thenReturn(Optional.empty());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.soumettre("MS00000007", gestionnaireRh, rhMakerAuth));
        assertTrue(e.getMessage().contains("Aucun taux validé"));
        verify(missionRepo, never()).save(any());
    }

    @Test
    void seulLAuteurDuBrouillonLeModifieSoumetOuSupprime() {
        Mission m = brouillon();
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));

        // Un autre RH MAKER
        assertThrows(AccessDeniedException.class, () -> service.soumettre("MS00000007", autreGestionnaireRh, rhMakerAuth));
        assertThrows(AccessDeniedException.class, () -> service.supprimer("MS00000007", autreGestionnaireRh, rhMakerAuth));
        assertThrows(AccessDeniedException.class,
                () -> service.enregistrerBrouillon("MS00000007", saisie(1, null), autreGestionnaireRh, rhMakerAuth));
        // Le missionnaire lui-même
        assertThrows(AccessDeniedException.class, () -> service.soumettre("MS00000007", collaborateur, collaborateurAuth));
        assertThrows(AccessDeniedException.class, () -> service.supprimer("MS00000007", collaborateur, collaborateurAuth));
        assertFalse(MissionService.peutModifier(m, collaborateur, collaborateurAuth));
        assertTrue(MissionService.peutModifier(m, gestionnaireRh, rhMakerAuth));
        verify(missionRepo, never()).delete(any());
    }

    @Test
    void leRhQuiAPerduLeRoleMakerNeModifiePlusSonBrouillon() {
        Mission m = brouillon();
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));
        assertThrows(AccessDeniedException.class, () -> service.soumettre("MS00000007", gestionnaireRh, rhSeulAuth));
        assertFalse(MissionService.peutModifier(m, gestionnaireRh, rhSeulAuth));
    }

    @Test
    void uneMissionSoumiseNestPlusModifiableNiSupprimable() {
        Mission m = mission(7, collaborateur, EtapeMission.VALIDATION_DRH);
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));

        assertThrows(IllegalArgumentException.class, () -> service.supprimer("MS00000007", gestionnaireRh, rhMakerAuth));
        assertThrows(IllegalArgumentException.class, () -> service.soumettre("MS00000007", gestionnaireRh, rhMakerAuth));
        assertFalse(MissionService.peutModifier(m, gestionnaireRh, rhMakerAuth));
    }

    @Test
    void lAuteurSupprimeSonBrouillon() {
        Mission m = brouillon();
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(m));
        service.supprimer("MS00000007", gestionnaireRh, rhMakerAuth);
        verify(missionRepo).delete(m);
    }

    // ── Consultation ─────────────────────────────────────────────────────────

    @Test
    void leMissionnaireConsulteSesMissionsSansLesSaisir() {
        Mission b = brouillon();
        Mission s = mission(8, collaborateur, EtapeMission.VALIDATION_DRH);

        assertTrue(MissionService.peutConsulter(b, collaborateur, collaborateurAuth));
        assertTrue(MissionService.peutConsulter(s, collaborateur, collaborateurAuth));
        assertFalse(MissionService.peutConsulter(s, collegue, collaborateurAuth));
        assertTrue(MissionService.peutConsulter(s, collegue, rhSeulAuth));
        assertFalse(MissionService.peutConsulter(b, collegue, rhSeulAuth));   // brouillon d'un autre
    }

    // ── Outils ───────────────────────────────────────────────────────────────

    private MissionService.Saisie saisie(Integer idMissionnaire, Integer idCategorie) {
        return new MissionService.Saisie(idMissionnaire, afg.achat.afgApprovAchat.model.perdiem.Civilite.MADAME, idCategorie, " ", " TULEAR, MADAGASCAR ", 1,
                "Mission d'aménagement de l'agence de Tuléar", DEPART, DEPART, RETOUR, RETOUR, 1, null);
    }

    /** Brouillon n° 7 du collaborateur, saisi par le gestionnaire RH. */
    private Mission brouillon() {
        return mission(7, collaborateur, EtapeMission.BROUILLON);
    }

    /** Mission du missionnaire donné, saisie par le gestionnaire RH. */
    private Mission mission(int id, Utilisateur missionnaire, EtapeMission statut) {
        Mission m = new Mission();
        m.setId(String.format("MS%08d", id));
        m.setMissionnaire(missionnaire);
        m.setCivilite(afg.achat.afgApprovAchat.model.perdiem.Civilite.MADAME);
        m.setSaisiPar(gestionnaireRh);
        m.setCategorie(cadreMoyen);
        m.setDestination("TULEAR, MADAGASCAR");
        m.setZone(madagascar);
        m.setObjet("Objet");
        m.setDateDepartAller(DEPART);
        m.setDateArriveeAller(DEPART);
        m.setDateDepartRetour(RETOUR);
        m.setDateArriveeRetour(RETOUR);
        m.setTransport(avion);
        m.setStatut(statut);
        return m;
    }

    private BaremePerDiem bareme(int id, CategoriePersonnel c, BigDecimal montant) {
        BaremePerDiem b = new BaremePerDiem();
        b.setId(id);
        b.setCategorie(c);
        b.setZone(madagascar);
        b.setMontant(montant);
        b.setDevise(mga);
        b.setDateEffet(LocalDate.of(2026, 1, 1));
        b.setStatut(BaremePerDiem.Statut.VALIDE);
        return b;
    }

    private static Poste poste(int id, String libelle) {
        Poste p = new Poste(libelle);
        p.setId(id);
        return p;
    }

    private static Utilisateur utilisateur(int id, Poste poste) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom("NOM" + id);
        u.setPoste(poste);
        return u;
    }

    private static Authentication auth(String... roles) {
        return new UsernamePasswordAuthenticationToken("u", "p",
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }
}
