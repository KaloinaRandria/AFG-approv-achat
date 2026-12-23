package afg.achat.afgApprovAchat.configuration;

import afg.achat.afgApprovAchat.model.audit.EvenementConnexion;
import afg.achat.afgApprovAchat.model.utilisateur.Role;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.audit.JournalConnexionService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.filter.RequestContextFilter;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Avec la vraie chaîne de sécurité : chaque connexion, échec et déconnexion est inscrit une fois, pas deux. */
class JournalConnexionIntegrationTest {

    @Configuration
    @EnableWebMvc
    @ImportAutoConfiguration(SecurityAutoConfiguration.class)
    @Import({WebSecurityConfig.class, MyAuthenticationProvider.class, LoginSuccessHandler.class, EcouteurConnexions.class})
    static class Chaine {
    }

    /** Jeton CSRF en session et dans le formulaire (masqué par des zéros), comme l'écrit Thymeleaf. */
    private static RequestPostProcessor csrf() {
        return requete -> {
            byte[] jeton = "jeton-de-test".getBytes(StandardCharsets.UTF_8);
            byte[] masque = new byte[jeton.length * 2];
            System.arraycopy(jeton, 0, masque, jeton.length, jeton.length);
            requete.getSession().setAttribute(HttpSessionCsrfTokenRepository.class.getName() + ".CSRF_TOKEN",
                    new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "jeton-de-test"));
            requete.setParameter("_csrf", Base64.getUrlEncoder().encodeToString(masque));
            return requete;
        };
    }

    @Test
    void chaqueEvenementUneFois() {
        ActiveDirectory annuaire = mock(ActiveDirectory.class);
        UtilisateurService utilisateurs = mock(UtilisateurService.class);
        JournalConnexionService journal = mock(JournalConnexionService.class);
        Utilisateur soa = new Utilisateur();
        soa.setMail("soa@afgbank.mg");
        soa.setRoles(Set.of(new Role("USER")));

        new WebApplicationContextRunner()
                .withUserConfiguration(Chaine.class)
                // Déjà construits : Spring n'y injecte pas les dépendances de la vraie classe
                .withInitializer(c -> {
                    c.getBeanFactory().registerSingleton("annuaire", annuaire);
                    c.getBeanFactory().registerSingleton("utilisateurs", utilisateurs);
                    c.getBeanFactory().registerSingleton("journal", journal);
                })
                .run(contexte -> {
                    when(annuaire.authentify("soa@afgbank.mg", "bon")).thenReturn(true);
                    when(utilisateurs.getUtilisateurByMail("soa@afgbank.mg")).thenReturn(soa);
                    MockMvc mvc = MockMvcBuilders.webAppContextSetup(contexte)
                            .addFilters(new RequestContextFilter(), contexte.getBean(FilterChainProxy.class)).build();

                    mvc.perform(post("/login").with(csrf()).param("email", "soa@afgbank.mg").param("password", "faux")
                            .header("User-Agent", "Firefox"));
                    verify(journal).enregistrerEchec(eq("soa@afgbank.mg"), contains("incorrect"), eq("127.0.0.1"), eq("Firefox"));

                    var session = (MockHttpSession) mvc.perform(post("/login").with(csrf()).param("email", "soa@afgbank.mg")
                            .param("password", "bon").header("User-Agent", "Firefox")).andReturn().getRequest().getSession(false);
                    assertNotNull(session);
                    verify(journal).enregistrer(EvenementConnexion.CONNEXION, soa, "127.0.0.1", "Firefox");

                    mvc.perform(post("/logout").session(session).with(csrf()));
                    verify(journal).enregistrer(eq(EvenementConnexion.DECONNEXION), eq(soa), any(), any());
                    verifyNoMoreInteractions(journal);
                });
    }
}
