package afg.achat.afgApprovAchat.service.numerotation;

import afg.achat.afgApprovAchat.model.bonCommande.CompteurBonCommande;
import afg.achat.afgApprovAchat.model.perdiem.CompteurOrdreMission;
import afg.achat.afgApprovAchat.repository.bonCommande.CompteurBonCommandeRepo;
import afg.achat.afgApprovAchat.repository.perdiem.CompteurOrdreMissionRepo;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NumerotationServiceTest {

    private static final int ANNEE = LocalDate.now().getYear();
    private static final Authentication ADMIN = auth("ROLE_ADMIN");
    private static final Authentication MG = auth("ROLE_MOYENS_GENERAUX");
    private static final Authentication RH_MAKER = auth("ROLE_RH", "ROLE_MAKER");

    @Mock CompteurBonCommandeRepo compteurBonCommandeRepo;
    @Mock CompteurOrdreMissionRepo compteurOrdreMissionRepo;
    @Mock MissionRepo missionRepo;
    @InjectMocks NumerotationService service;

    private static Authentication auth(String... roles) {
        return new TestingAuthenticationToken("test", null, roles);
    }

    @Test
    void ordreDeMissionContinueLaNumerotationPapier() {
        CompteurOrdreMission compteur = new CompteurOrdreMission(ANNEE, 1);
        when(compteurOrdreMissionRepo.verrouiller(ANNEE)).thenReturn(Optional.of(compteur));
        when(missionRepo.plusGrandeSequenceOm(ANNEE)).thenReturn(1);

        String numero = service.definirProchain(TypeNumerotation.ORDRE_MISSION, 94, RH_MAKER);

        assertEquals(String.format("094/%02d", ANNEE % 100), numero);
        assertEquals(93, compteur.getDernierNumero());   // le prochain attribué est 93 + 1
        verify(compteurOrdreMissionRepo).creerSiAbsent(ANNEE);
        verify(compteurOrdreMissionRepo).save(compteur);
    }

    @Test
    void bonDeCommandePeutRevenirEnArriereTantQueLeNumeroEstLibre() {
        CompteurBonCommande compteur = new CompteurBonCommande(ANNEE, 500);
        when(compteurBonCommandeRepo.verrouiller(ANNEE)).thenReturn(Optional.of(compteur));
        when(compteurBonCommandeRepo.plusGrandNumeroUtilise(ANNEE)).thenReturn(13);

        assertTrue(service.definirProchain(TypeNumerotation.BON_COMMANDE, 14, MG).endsWith(ANNEE + "-14"));
        assertEquals(13, compteur.getDernierNumero());
    }

    @Test
    void numeroDejaUtiliseRefuse() {
        CompteurBonCommande compteur = new CompteurBonCommande(ANNEE, 13);
        when(compteurBonCommandeRepo.verrouiller(ANNEE)).thenReturn(Optional.of(compteur));
        when(compteurBonCommandeRepo.plusGrandNumeroUtilise(ANNEE)).thenReturn(13);

        assertThrows(IllegalArgumentException.class,
                () -> service.definirProchain(TypeNumerotation.BON_COMMANDE, 13, MG));
        assertEquals(13, compteur.getDernierNumero());
        verify(compteurBonCommandeRepo, never()).save(any());
    }

    @Test
    void numeroInvalideRefuse() {
        for (Integer n : new Integer[]{null, 0, -5, NumerotationService.NUMERO_MAX + 1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.definirProchain(TypeNumerotation.BON_COMMANDE, n, ADMIN));
        }
        verifyNoInteractions(compteurBonCommandeRepo);
    }

    @Test
    void chaqueServiceNeRegleQueSesDocuments() {
        assertThrows(AccessDeniedException.class,
                () -> service.definirProchain(TypeNumerotation.ORDRE_MISSION, 94, MG));
        assertThrows(AccessDeniedException.class,
                () -> service.definirProchain(TypeNumerotation.BON_COMMANDE, 94, RH_MAKER));
        assertThrows(AccessDeniedException.class,
                () -> service.definirProchain(TypeNumerotation.ORDRE_MISSION, 94, auth("ROLE_RH")));
        verifyNoInteractions(compteurBonCommandeRepo, compteurOrdreMissionRepo);
    }

    @Test
    void etatSansCompteurCommenceAUn() {
        when(compteurBonCommandeRepo.findById(ANNEE)).thenReturn(Optional.empty());

        List<NumerotationService.Etat> etats = service.etats(MG);

        assertEquals(1, etats.size());
        assertEquals(TypeNumerotation.BON_COMMANDE, etats.get(0).type());
        assertEquals(1, etats.get(0).prochain());
        assertEquals(1, etats.get(0).minimum());
    }
}
