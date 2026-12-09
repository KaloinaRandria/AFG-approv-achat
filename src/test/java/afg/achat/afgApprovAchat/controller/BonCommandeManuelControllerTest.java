package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeManuelService;
import afg.achat.afgApprovAchat.service.bonCommande.SaisieBonCommande;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import afg.achat.afgApprovAchat.service.workflow.WorkflowException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Lecture des lignes du formulaire du bon de commande, par une vraie requête HTTP simulée. */
@ExtendWith(MockitoExtension.class)
class BonCommandeManuelControllerTest {

    private static final String URL = "/bon-commande/manuel/sauvegarder";

    @Mock BonCommandeManuelService bonCommandeManuelService;
    @Mock UtilisateurService utilisateurService;
    @InjectMocks BonCommandeManuelController controller;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new Utilisateur(), null, List.of()));
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private List<SaisieBonCommande.Ligne> lignesRecues() {
        ArgumentCaptor<SaisieBonCommande> saisie = ArgumentCaptor.forClass(SaisieBonCommande.class);
        verify(bonCommandeManuelService).enregistrer(saisie.capture(), any(), any());
        return saisie.getValue().lignes();
    }

    @Test
    void uneVirguleNeCoupePasLaLigneUniqueDuBon() throws Exception {
        when(bonCommandeManuelService.enregistrer(any(), any(), any())).thenReturn(new BonCommandeMere());
        mvc.perform(post(URL)
                        .param("designation[]", "Souris, sans fil, noire").param("codeArticle[]", "SOU1")
                        .param("quantite[]", "15").param("unite[]", "Lot, 2 pièces").param("prixUnitaire[]", "1500,50")
                        .param("demandeFilleId[]", "50").param("resteACommander[]", "10.0"))
                .andExpect(status().is3xxRedirection());

        assertEquals(List.of(new SaisieBonCommande.Ligne("Souris, sans fil, noire", "SOU1", "15",
                "Lot, 2 pièces", "1500,50", "50", "10.0")), lignesRecues());
    }

    @Test
    void plusieursLignesRestentAligneesMemeAvecDesChampsVides() throws Exception {
        when(bonCommandeManuelService.enregistrer(any(), any(), any())).thenReturn(new BonCommandeMere());
        mvc.perform(post(URL)
                        .param("designation[]", "Pose, câblage", "Souris").param("codeArticle[]", "", "SOU1")
                        .param("quantite[]", "1", "15").param("unite[]", "", "Unité").param("prixUnitaire[]", "10", "100")
                        .param("demandeFilleId[]", "", "50").param("resteACommander[]", "", "10.0"))
                .andExpect(status().is3xxRedirection());

        assertEquals(List.of(new SaisieBonCommande.Ligne("Pose, câblage", "", "1", "", "10", "", ""),
                new SaisieBonCommande.Ligne("Souris", "SOU1", "15", "Unité", "100", "50", "10.0")), lignesRecues());
    }

    @Test
    void enErreurLesLignesDeDemandeChoisiesSontConservees() throws Exception {
        when(bonCommandeManuelService.enregistrer(any(), any(), any())).thenThrow(new WorkflowException("refus"));
        mvc.perform(post(URL).param("designation[]", "A", "B", "C").param("demandeFilleId[]", "50", "", "51"))
                .andExpect(redirectedUrl("/bon-commande/manuel/nouveau?lignes=50,51"));
    }

    @Test
    void unFormulaireSansLigneNePlantePas() throws Exception {
        when(bonCommandeManuelService.enregistrer(any(), any(), any())).thenThrow(new WorkflowException("refus"));
        mvc.perform(post(URL)).andExpect(redirectedUrl("/bon-commande/manuel/nouveau"));
        assertEquals(List.of(), lignesRecues());
    }
}
