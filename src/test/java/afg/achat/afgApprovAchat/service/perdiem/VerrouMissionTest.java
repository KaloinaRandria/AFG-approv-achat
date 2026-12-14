package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.repository.perdiem.MissionRepo;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VerrouMissionTest {

    @Mock MissionRepo missionRepo;
    @Mock EntityManager entityManager;

    @InjectMocks VerrouMission verrou;

    private Mission mission;

    @BeforeEach
    void setUp() {
        mission = new Mission();
        mission.setId("MS00000007");
        mission.setStatut(EtapeMission.VALIDATION_CG);
        when(missionRepo.verrouiller("MS00000007")).thenReturn(Optional.of("MS00000007"));
        when(missionRepo.findById("MS00000007")).thenReturn(Optional.of(mission));
    }

    @Test
    void verrouilleAvantDeRelire() {
        assertSame(mission, verrou.verrouiller("MS00000007", EtapeMission.VALIDATION_CG));

        InOrder ordre = inOrder(missionRepo, entityManager);
        ordre.verify(missionRepo).verrouiller("MS00000007");
        ordre.verify(missionRepo).findById("MS00000007");
        ordre.verify(entityManager).refresh(mission);
    }

    /** La première décision a fait avancer la mission pendant que la seconde attendait le verrou. */
    @Test
    void refuseSiLaRelectureMontreUneAutreEtape() {
        doAnswer(i -> {
            mission.setStatut(EtapeMission.VALIDATION_SG);
            return null;
        }).when(entityManager).refresh(mission);

        var e = assertThrows(IllegalArgumentException.class, () -> verrou.verrouiller("MS00000007", EtapeMission.VALIDATION_CG));
        assertTrue(e.getMessage().contains(EtapeMission.VALIDATION_SG.getLibelle()));
    }

    @Test
    void sansEtapeVueLeVerrouSuffit() {
        assertSame(mission, verrou.verrouiller("MS00000007", null));
        verify(entityManager).refresh(mission);
    }

    @Test
    void missionIntrouvable() {
        when(missionRepo.verrouiller("MS00000008")).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> verrou.verrouiller("MS00000008", null));
        verifyNoInteractions(entityManager);
    }
}
