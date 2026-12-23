package afg.achat.afgApprovAchat.service.interim;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.interim.Interim;
import afg.achat.afgApprovAchat.model.interim.Interim.Statut;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.interim.InterimRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Mail du premier jour : une seule fois par intérim, et seulement s'il y a des dossiers en attente. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterimRappelServiceTest {

    @Mock InterimRepo interimRepo;
    @Mock DemandesInterimService demandesInterimService;
    @Mock EmailSenderService mails;
    @Mock afg.achat.afgApprovAchat.service.bonCommande.BonCommandeManuelService bonCommandeManuelService;
    @Mock afg.achat.afgApprovAchat.service.perdiem.MissionWorkflowService missionWorkflowService;
    @Mock afg.achat.afgApprovAchat.service.stock.InventaireService inventaireService;
    @InjectMocks InterimRappelService service;

    private final LocalDate jour = InterimService.aujourdhui();
    private final Interim interim = new Interim();

    private static Utilisateur personne(int id) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom("P" + id);
        u.setPrenom("X");
        u.setMail("p" + id + "@exemple.mg");
        return u;
    }

    @BeforeEach
    void preparer() {
        interim.setId(10);
        interim.setTitulaire(personne(1));
        interim.setInterimaire(personne(2));
        interim.setStatut(Statut.VALIDE);
        interim.setDateDebut(jour);
        interim.setDateFin(jour.plusDays(5));
        interim.setDateDecision(jour.minusDays(1).atStartOfDay());
        DemandeMere d = mock(DemandeMere.class);
        when(d.getId()).thenReturn("DM1");
        when(d.getDemandeur()).thenReturn(personne(3));
        when(d.getStatut()).thenReturn(StatutDemande.VALIDATION_N3);
        when(interimRepo.findEnVigueur(jour, Statut.VALIDE)).thenReturn(List.of(interim));
        when(interimRepo.findById(10)).thenReturn(Optional.of(interim));
        when(demandesInterimService.enAttenteDe(any(), any(), anyInt())).thenReturn(new PageImpl<>(List.of(d)));
    }

    @Test
    void valideAvantSonDebutIlEstRappeleLePremierMatin() {
        service.rappelerChaqueMatin();
        verify(mails).sendEmail(argThat(m -> m.getTemplateName().equals("interimDebut")
                && m.getMailTo().equals("p2@exemple.mg")));
    }

    @Test
    void valideLeJourMemeIlNEstPrevenuQuALaValidation() {
        interim.setDateDecision(jour.atTime(6, 0));
        service.rappelerChaqueMatin();
        verify(mails, never()).sendEmail(any());
        service.apresValidation(10);
        verify(mails).sendEmail(any());
    }

    @Test
    void aVenirIlNEstPasPrevenuALaValidation() {
        interim.setDateDebut(jour.plusDays(1));
        service.apresValidation(10);
        verify(mails, never()).sendEmail(any());
    }

    @Test
    void sansDemandeEnAttentePasDeMail() {
        when(demandesInterimService.enAttenteDe(any(), any(), anyInt())).thenReturn(Page.empty());
        service.rappelerChaqueMatin();
        verify(mails, never()).sendEmail(any());
    }

    @Test
    void sansDemandeMaisAvecUnBonDeCommandeIlEstPrevenu() {
        when(demandesInterimService.enAttenteDe(any(), any(), anyInt())).thenReturn(Page.empty());
        when(bonCommandeManuelService.aDeciderParInterim(interim.getInterimaire(), null, interim.getTitulaire()))
                .thenReturn(List.of(new afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere()));
        service.rappelerChaqueMatin();
        verify(mails).sendEmail(argThat(m -> List.of("1 bon(s) de commande à valider").equals(m.getProps().get("autres"))));
    }

    /** afg-rh valide le congé sans passer par l'application : rappel le lendemain matin, une seule fois. */
    @Test
    void repriseDUnCongeDejaCommenceRappeleeLeLendemain() {
        interim.setSource(Interim.Source.RH);
        interim.setDateDebut(jour.minusDays(3));
        interim.setDateDecision(jour.minusDays(1).atTime(15, 0));
        service.rappelerChaqueMatin();
        verify(mails).sendEmail(any());
        interim.setDateDecision(jour.minusDays(2).atTime(15, 0));
        service.rappelerChaqueMatin();
        verify(mails, times(1)).sendEmail(any());
    }

    @Test
    void interimDejaCommenceNEstPasRappeleChaqueMatin() {
        interim.setDateDebut(jour.minusDays(1));
        interim.setDateDecision(jour.minusDays(4).atStartOfDay());
        service.rappelerChaqueMatin();
        verify(mails, never()).sendEmail(any());
    }
}
