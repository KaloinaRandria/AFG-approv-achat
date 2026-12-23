package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.demande.DemandeMereSpec;
import afg.achat.afgApprovAchat.repository.demande.DemandeMereSpec.SearchCriteria;
import afg.achat.afgApprovAchat.service.demande.DemandeMereService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Liste des demandes : les refusées n'apparaissent que si on les demande par le filtre Statut. */
@ExtendWith(MockitoExtension.class)
class DemandeControllerListeTest {

    @Mock DemandeMereService demandeMereService;
    @Mock UtilisateurService utilisateurService;
    @Mock afg.achat.afgApprovAchat.service.interim.InterimService interimService;
    @Mock afg.achat.afgApprovAchat.service.interim.DemandesInterimService demandesInterimService;
    @InjectMocks DemandeController controller;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private SearchCriteria criteres(String role, String parametres) throws Exception {
        Utilisateur moi = new Utilisateur();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(moi, null, AuthorityUtils.createAuthorityList(role)));
        when(utilisateurService.getUtilisateurByMail(any())).thenReturn(moi);
        when(demandeMereService.search(any(), anyInt(), anyInt(), any(), any())).thenReturn(Page.empty());

        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/demande/list" + parametres)).andExpect(status().isOk());

        ArgumentCaptor<SearchCriteria> recus = ArgumentCaptor.forClass(SearchCriteria.class);
        verify(demandeMereService).search(recus.capture(), anyInt(), anyInt(), any(), any());
        return recus.getValue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_ADMIN", "ROLE_MOYENS_GENERAUX", "ROLE_SG", "ROLE_USER"})
    void refuseesMasqueesParDefautSaufPourLAudit(String role) throws Exception {
        assertTrue(criteres(role, "").masquerRefusees());
    }

    @Test
    void lAuditVoitLesRefuseesSansFiltrer() throws Exception {
        assertFalse(criteres("ROLE_AUDIT", "").masquerRefusees());
    }

    @Test
    void refuseesMasqueesQuandSeulsLesAutresFiltresServent() throws Exception {
        assertTrue(criteres("ROLE_ADMIN", "?statut=0&priorite=P1").masquerRefusees());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_ADMIN", "ROLE_MOYENS_GENERAUX", "ROLE_SG", "ROLE_USER"})
    void refuseesAfficheesAvecLeFiltreStatut(String role) throws Exception {
        SearchCriteria c = criteres(role, "?statut=" + StatutDemande.REFUSE);
        assertFalse(c.masquerRefusees());
        assertEquals(StatutDemande.REFUSE, c.statut());
    }

    @Test
    void lesDemandesParInterimSAjoutentEtSeFiltrentParLaPortee() throws Exception {
        var p = new DemandeMereSpec.ParInterim(0, List.of(), List.of());
        when(demandesInterimService.aTraiterPar(any())).thenReturn(p);
        SearchCriteria tout = criteres("ROLE_USER", "");
        assertSame(p, tout.parInterim());
        assertFalse(tout.interimSeulement());
        assertNotNull(tout.demandeurIds());
        clearInvocations(demandeMereService);
        SearchCriteria seules = criteres("ROLE_USER", "?scope=INTERIM");
        assertTrue(seules.interimSeulement());
        assertNull(seules.demandeurIds());
        clearInvocations(demandeMereService);
        assertNull(criteres("ROLE_USER", "?scope=ME").parInterim(), "« Mes demandes » reste personnel");
    }

    @Test
    void laPorteeInterimSansInterimNOuvreRien() throws Exception {
        SearchCriteria c = criteres("ROLE_USER", "?scope=INTERIM");
        assertFalse(c.interimSeulement());
        assertNotNull(c.demandeurIds());
    }

    @Test
    void laRequeteEcarteLesRefuseesSeulementSiDemande() {
        assertEquals(1, exclusionsDesRefusees(SearchCriteria.builder().masquerRefusees(true).build()));
        assertEquals(0, exclusionsDesRefusees(SearchCriteria.builder().build()));
    }

    @SuppressWarnings("unchecked")
    private static long exclusionsDesRefusees(SearchCriteria c) {
        Root<DemandeMere> root = mock(Root.class);
        CriteriaQuery<Object> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        DemandeMereSpec.build(c).toPredicate(root, query, cb);
        return mockingDetails(cb).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("notEqual")
                        && List.of(i.getArguments()[1]).contains((Object) StatutDemande.REFUSE))
                .count();
    }
}
