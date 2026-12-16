package afg.achat.afgApprovAchat.service.paiement;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.paiement.PaiementDirect;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.paiement.PaiementDirectRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Paiement direct : le taux en ariary est saisi par la Finance au moment du paiement. */
@ExtendWith(MockitoExtension.class)
class PaiementDirectServiceTest {

    @Mock PaiementDirectRepo repo;
    @InjectMocks PaiementDirectService service;

    private final Utilisateur finance = new Utilisateur();
    private DemandeMere demande;
    private PaiementDirect paiement;

    @BeforeEach
    void setUp() {
        demande = new DemandeMere();
        ReflectionTestUtils.setField(demande, "id", "DA-1");
        demande.setStatut(StatutDemande.VALIDE);
        paiement = new PaiementDirect();
        paiement.setDemande(demande);
        paiement.setStatut(PaiementDirect.StatutPaiementDirect.TRANSMISE_FINANCE);
        paiement.setMontant(1000.0);
        lenient().when(repo.findByDemande(demande)).thenReturn(Optional.of(paiement));
    }

    private static Devise devise(String code, double cours) {
        Devise d = new Devise();
        d.setAcronyme(code);
        d.setCoursAriary(String.valueOf(cours));
        return d;
    }

    /** Demande en euros au taux indicatif de 5 000 MGA. */
    private void enEuros() {
        demande.appliquerDevise(devise("EUR", 5000), LocalDateTime.of(2026, 11, 2, 10, 0));
    }

    @Test
    void annuleLePaiementEnGardantLaTransmission() {
        LocalDateTime transmission = LocalDateTime.of(2026, 12, 8, 10, 0);
        paiement.setDateTransmission(transmission);

        service.annuler(demande);

        assertThat(paiement.getStatut()).isEqualTo(PaiementDirect.StatutPaiementDirect.ANNULE);
        assertThat(paiement.getDateTransmission()).isEqualTo(transmission);
        assertThat(demande.getStatutTransmissionFinance()).isEqualTo(DemandeMere.StatutTransmissionFinance.ANNULEE);
        verify(repo).save(paiement);
        // Un paiement annulé ne se paie plus, même si la demande était encore vue comme validée
        assertThat(service.marquerCommePayee(demande, finance, null, null)).isFalse();
    }

    @Test
    void lAnnulationDemandeeBloqueLePaiementJusquAuRefus() {
        service.demanderAnnulation(demande, finance, "Doublon");

        assertThat(service.getAnnulationEnAttente(demande)).containsSame(paiement);
        assertThatThrownBy(() -> service.marquerCommePayee(demande, finance, null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("annulation");
        assertThat(paiement.getStatut()).isEqualTo(PaiementDirect.StatutPaiementDirect.TRANSMISE_FINANCE);

        service.refuserAnnulation(paiement);

        assertThat(service.getAnnulationEnAttente(demande)).isEmpty();
        assertThat(service.marquerCommePayee(demande, finance, null, null)).isTrue();
    }

    @Test
    void unPaiementFaitNeSAnnulePas() {
        paiement.setStatut(PaiementDirect.StatutPaiementDirect.PAYEE);

        assertThatThrownBy(() -> service.annuler(demande)).isInstanceOf(IllegalStateException.class);

        assertThat(paiement.getStatut()).isEqualTo(PaiementDirect.StatutPaiementDirect.PAYEE);
        verify(repo, never()).save(any());
    }

    @Test
    void enregistreLeTauxSaisiParLaFinance() {
        enEuros();

        boolean ok = service.marquerCommePayee(demande, finance, " virement ",
                new PaiementDirectService.Reglement(1000.0, 5123.45, LocalDate.of(2026, 12, 4)));

        assertThat(ok).isTrue();
        assertThat(paiement.getStatut()).isEqualTo(PaiementDirect.StatutPaiementDirect.PAYEE);
        assertThat(paiement.getCodeDevise()).isEqualTo("EUR");
        assertThat(paiement.getMontantPaye()).isEqualTo(1000.0);
        assertThat(paiement.getTauxChange()).isEqualTo(5123.45);
        assertThat(paiement.getDateTaux()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(paiement.getMontantPayeAriary()).isEqualTo(5_123_450.0);
        assertThat(paiement.getPayePar()).isSameAs(finance);
        assertThat(paiement.getCommentairePaiement()).isEqualTo("virement");
        assertThat(demande.getStatutTransmissionFinance()).isEqualTo(DemandeMere.StatutTransmissionFinance.PAYEE);
        verify(repo).save(paiement);
    }

    @Test
    void leTauxIndicatifDeLaDemandeNeChangePas() {
        enEuros();

        service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(1000.0, 5200.0, null));

        assertThat(demande.getTauxChange()).isEqualTo(5000.0);
        assertThat(paiement.getDateTaux()).isEqualTo(LocalDate.now());
    }

    @Test
    void tauxObligatoirePourUneDeviseEtrangere() {
        enEuros();

        assertThatThrownBy(() -> service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(1000.0, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("EUR");
        assertThatThrownBy(() -> service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(1000.0, 0.0, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(paiement.getStatut()).isEqualTo(PaiementDirect.StatutPaiementDirect.TRANSMISE_FINANCE);
        verify(repo, never()).save(any());
    }

    @Test
    void ariaryAuTaux1QuelQueSoitLeTauxSaisi() {
        service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(250_000.0, 4000.0, null));

        assertThat(paiement.getCodeDevise()).isEqualTo("MGA");
        assertThat(paiement.getTauxChange()).isEqualTo(1.0);
        assertThat(paiement.getMontantPayeAriary()).isEqualTo(250_000.0);
        assertThat(paiement.getLibelleReglement()).isEqualTo("250 000,00 MGA");
    }

    @Test
    void sansMontantSaisiLeMontantAttenduEstPaye() {
        enEuros();

        service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(null, 5000.0, null));

        assertThat(paiement.getMontantPaye()).isEqualTo(1000.0);
        assertThat(paiement.getMontantPayeAriary()).isEqualTo(5_000_000.0);
    }

    @Test
    void montantPayeNulRefuse() {
        enEuros();

        assertThatThrownBy(() -> service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(0.0, 5000.0, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refuseSiLaDemandeNEstPasTransmiseALaFinance() {
        enEuros();
        paiement.setStatut(PaiementDirect.StatutPaiementDirect.A_TRANSMETTRE);

        assertThat(service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(1000.0, 5000.0, null))).isFalse();
        verify(repo, never()).save(any());
    }

    @Test
    void montantEnAriaryArrondiAuCentime() {
        assertThat(PaiementDirectService.enAriary(33.33, 4999.999)).isEqualTo(166_649.97);
    }

    @Test
    void libelleDuReglementEnDevise() {
        enEuros();
        service.marquerCommePayee(demande, finance, null,
                new PaiementDirectService.Reglement(12_000.0, 5029.58, LocalDate.of(2026, 12, 5)));

        assertThat(paiement.getLibelleReglement())
                .isEqualTo("12 000,00 EUR au cours de 5 029,58 MGA du 05/12/2026, soit 60 354 960,00 MGA");
    }

    @Test
    void reglementsParDemandeIgnoreLesPaiementsSansTaux() {
        PaiementDirect ancien = new PaiementDirect();
        DemandeMere autre = new DemandeMere();
        ReflectionTestUtils.setField(autre, "id", "DA-2");
        ancien.setDemande(autre);
        paiement.setMontantPaye(10.0);
        paiement.setTauxChange(1.0);
        paiement.setMontantPayeAriary(10.0);
        when(repo.findByDemandeIdIn(any())).thenReturn(java.util.List.of(paiement, ancien));

        assertThat(service.reglementsParDemande(java.util.List.of(demande, autre)))
                .containsOnlyKeys("DA-1");
    }
}
