package afg.achat.afgApprovAchat.service.perdiem;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission.Decision;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.perdiem.ValidationMissionRepo;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.service.interim.InterimService.Destinataire;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Mail « à valider » d'une mission : pas à qui a déjà décidé une autre étape par intérim. */
@ExtendWith(MockitoExtension.class)
class MissionNotificationInterimTest {

    @Mock EmailSenderService mails;
    @Mock UtilisateurService utilisateurService;
    @Mock InterimService interimService;
    @Mock ValidationMissionRepo validationRepo;
    @InjectMocks MissionNotificationService service;

    private static Utilisateur personne(int id) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom("P" + id);
        u.setPrenom("X");
        u.setMail("p" + id + "@exemple.mg");
        return u;
    }

    @Test
    void lInterimaireDuControleurEtDuSgNEstPasPrevenuDeLaSecondeEtape() {
        Utilisateur sg = personne(5), controleur = personne(4), interimaire = personne(6);
        Mission m = new Mission();
        m.setMissionnaire(personne(1));
        m.setSaisiPar(personne(2));
        m.setDateDepartAller(LocalDate.of(2026, 12, 28));
        m.setDateArriveeRetour(LocalDate.of(2026, 12, 30));
        m.setStatut(EtapeMission.VALIDATION_SG);
        when(utilisateurService.getUtilisateursByRole(any())).thenReturn(List.of(sg));
        when(interimService.avecInterimaires(any(), any(Utilisateur[].class)))
                .thenReturn(List.of(new Destinataire(sg, null), new Destinataire(interimaire, sg)));
        when(validationRepo.historique(any())).thenReturn(List.of(new ValidationMission(m, EtapeMission.VALIDATION_CG,
                Decision.APPROBATION, interimaire, controleur, null)));

        service.aValider(m);

        verify(mails).sendEmail(argThat(x -> x.getMailTo().equals("p5@exemple.mg")));
        verify(mails, never()).sendEmail(argThat(x -> x.getMailTo().equals("p6@exemple.mg")));
    }
}
