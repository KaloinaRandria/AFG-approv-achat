package afg.achat.afgApprovAchat.service.workflow;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.demande.DemandeMere.StatutTransmissionFinance;
import afg.achat.afgApprovAchat.model.demande.ValidationDemande;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.BonSortieService;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeService;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.demande.ValidationDemandeService;
import afg.achat.afgApprovAchat.service.paiement.PaiementDirectService;
import afg.achat.afgApprovAchat.service.util.HistoriqueFinanceDemandeService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AnnulationDemandeServiceTest {

    @Mock DemandeMereService demandeMereService;
    @Mock BonCommandeService bonCommandeService;
    @Mock BonSortieService bonSortieService;
    @Mock ValidationDemandeService validationDemandeService;
    @Mock PaiementDirectService paiementDirectService;
    @Mock HistoriqueFinanceDemandeService historiqueFinanceDemandeService;
    @Mock UtilisateurService utilisateurService;
    @Mock EmailSenderService ess;
    @InjectMocks AnnulationDemandeService service;

    private final Utilisateur demandeur = utilisateur(10);
    private final Utilisateur mg = utilisateur(20);
    private final Authentication checker = auth("ROLE_MOYENS_GENERAUX", "ROLE_CHECKER");
    private DemandeMere demande;

    @BeforeEach
    void setUp() {
        demande = new DemandeMere();
        demande.setDemandeur(demandeur);
        demande.setStatut(StatutDemande.VALIDE);
        when(bonCommandeService.getNumerosBonsActifs(any())).thenReturn(List.of());
        when(validationDemandeService.getHistorique(any())).thenReturn(List.of());
    }

    @Test
    void annuleUneDemandeSansEngagement() {
        demande.setStatutTransmissionFinance(StatutTransmissionFinance.A_TRANSMETTRE);

        service.annuler(demande, mg, checker, "  Projet abandonné ");

        verify(demandeMereService).verrouillerEtRelire(demande);
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.ANNULEE);
        verify(validationDemandeService).logAnnulation(demande, mg, "Projet abandonné");
        assertEquals("Projet abandonné", demande.getMotifAnnulation());
        assertSame(mg, demande.getAnnulePar());
        assertNotNull(demande.getDateAnnulation());
        verify(paiementDirectService).annuler(demande);
        verify(historiqueFinanceDemandeService).logPaiementAnnule(demande, mg, "Projet abandonné");
        // La Finance n'avait pas encore reçu la demande : pas de mail pour elle
        verify(utilisateurService, never()).getUtilisateursByRole(any());
    }

    @Test
    void annuleUnPaiementTransmisEtPrevientLaFinance() {
        demande.setStatutTransmissionFinance(StatutTransmissionFinance.TRANSMISE_FINANCE);
        List<Utilisateur> finance = List.of(utilisateur(40));
        when(utilisateurService.getUtilisateursByRole("FINANCE")).thenReturn(finance);

        service.annuler(demande, mg, checker, "Doublon");

        verify(paiementDirectService).annuler(demande);
        verify(historiqueFinanceDemandeService).logPaiementAnnule(demande, mg, "Doublon");
        verify(demandeMereService).appliquerDecisionGlobale(demande, StatutDemande.ANNULEE);
        verify(ess).envoyerMailPaiementAnnule(demande, mg, "Doublon", finance);
    }

    @Test
    void sansPaiementDirectRienNEstTraceCoteFinance() {
        service.annuler(demande, mg, checker, "Doublon");

        verifyNoInteractions(paiementDirectService, historiqueFinanceDemandeService);
        assertEquals(StatutTransmissionFinance.NON_CONCERNEE, demande.getStatutTransmissionFinance());
    }

    @Test
    void previentLeDemandeurEtLesValideursUneSeuleFois() {
        Utilisateur controleur = utilisateur(30);
        when(validationDemandeService.getHistorique(demande)).thenReturn(
                List.of(action(mg), action(controleur), action(controleur), action(demandeur)));

        service.annuler(demande, mg, checker, "Doublon");

        ArgumentCaptor<Mail> mails = ArgumentCaptor.forClass(Mail.class);
        verify(ess, times(2)).sendEmail(mails.capture());
        assertEquals(List.of("u10@test.local", "u30@test.local"),
                mails.getAllValues().stream().map(Mail::getMailTo).toList());
    }

    @Test
    void motifObligatoire() {
        refuse(mg, checker, " ", "motif");
    }

    @Test
    void reserveeAuValidateurMgHorsSaPropreDemande() {
        refuse(mg, auth("ROLE_MOYENS_GENERAUX"), "x", "réservée");
        refuse(mg, auth("ROLE_SG", "ROLE_CHECKER"), "x", "réservée");
        refuse(demandeur, checker, "x", "réservée");
        assertTrue(service.peutAnnuler(demande, demandeur, auth("ROLE_ADMIN")));
    }

    @Test
    void seuleUneDemandeValideeSAnnule() {
        for (int statut : new int[]{StatutDemande.BROUILLON, StatutDemande.CREE, StatutDemande.VALIDATION_N4,
                StatutDemande.REFUSE, StatutDemande.ANNULEE}) {
            demande.setStatut(statut);
            refuse(mg, checker, "x", "Seule une demande validée");
        }
    }

    @Test
    void refuseeSiUnBonDeCommandeEstActif() {
        when(bonCommandeService.getNumerosBonsActifs(demande)).thenReturn(List.of("12122026-1"));
        refuse(mg, checker, "x", "12122026-1");
    }

    @Test
    void refuseeSiDesArticlesSontSortis() {
        when(bonSortieService.aDesSorties(demande)).thenReturn(true);
        refuse(mg, checker, "x", "bons de sortie");
    }

    @Test
    void refuseeSiPayee() {
        demande.setStatutTransmissionFinance(StatutTransmissionFinance.PAYEE);
        refuse(mg, checker, "x", "payée");
    }

    @Test
    void laRelectureSousVerrouLEmporteSurLEcran() {
        // Entre l'affichage et le clic, la Finance a payé la demande
        demande.setStatutTransmissionFinance(StatutTransmissionFinance.TRANSMISE_FINANCE);
        doAnswer(i -> {
            demande.setStatutTransmissionFinance(StatutTransmissionFinance.PAYEE);
            return null;
        }).when(demandeMereService).verrouillerEtRelire(demande);
        refuse(mg, checker, "x", "payée");
    }

    private void refuse(Utilisateur u, Authentication auth, String motif, String extrait) {
        WorkflowException e = assertThrows(WorkflowException.class, () -> service.annuler(demande, u, auth, motif));
        assertTrue(e.getMessage().contains(extrait), e.getMessage());
        verify(demandeMereService, never()).appliquerDecisionGlobale(any(), anyInt());
        verifyNoInteractions(ess, paiementDirectService, historiqueFinanceDemandeService);
    }

    private static ValidationDemande action(Utilisateur u) {
        ValidationDemande v = new ValidationDemande();
        v.setValidateur(u);
        return v;
    }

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
}
