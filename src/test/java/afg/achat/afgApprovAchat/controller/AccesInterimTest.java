package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.EtapeValidation;
import afg.achat.afgApprovAchat.model.stock.inventaire.Inventaire;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.bonCommande.BonCommandeMereRepo;
import afg.achat.afgApprovAchat.repository.stock.inventaire.InventaireRepo;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeManuelService;
import afg.achat.afgApprovAchat.service.interim.AccesInterim;
import afg.achat.afgApprovAchat.service.stock.InventaireService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Écrans des bons de commande et des inventaires : ouverts à l'intérimaire, fermés aux autres sans rôle. */
class AccesInterimTest {

    @Configuration
    @EnableMethodSecurity
    static class Securite {}

    private final BonCommandeManuelService bons = mock(BonCommandeManuelService.class);
    private final InventaireService inventaires = mock(InventaireService.class);
    private final BonCommandeMereRepo bonRepo = mock(BonCommandeMereRepo.class);
    private final InventaireRepo inventaireRepo = mock(InventaireRepo.class);
    private final UtilisateurService utilisateurs = mock(UtilisateurService.class);
    private final Utilisateur u = new Utilisateur();
    private AnnotationConfigApplicationContext spring;

    @BeforeEach
    void preparer() {
        u.setId(3);
        u.setMail("p3@exemple.mg");
        when(utilisateurs.getUtilisateurByMail(any())).thenReturn(u);
        when(bonRepo.findById("BC9")).thenReturn(Optional.of(new BonCommandeMere()));
        when(inventaireRepo.findById(8)).thenReturn(Optional.of(new Inventaire()));

        spring = new AnnotationConfigApplicationContext();
        spring.register(Securite.class);
        spring.registerBean("accesInterim", AccesInterim.class,
                () -> new AccesInterim(utilisateurs, bons, bonRepo, inventaires, inventaireRepo));
        for (Class<?> c : List.of(BonCommandeController.class, BonCommandeManuelController.class, InventaireController.class)) {
            enregistrer(c);
        }
        spring.refresh();
        connecter("ROLE_USER");
    }

    /** Contrôleur dont toutes les dépendances sont simulées. */
    private <T> void enregistrer(Class<T> c) {
        spring.registerBean(c, () -> {
            var constructeur = c.getDeclaredConstructors()[0];
            Object[] args = java.util.Arrays.stream(constructeur.getParameterTypes()).map(Mockito::mock).toArray();
            try {
                return c.cast(constructeur.newInstance(args));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private void connecter(String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(u, null, AuthorityUtils.createAuthorityList(role)));
    }

    @AfterEach
    void fermer() {
        SecurityContextHolder.clearContext();
        spring.close();
    }

    private void valider() {
        spring.getBean(BonCommandeManuelController.class).valider("BC9", null, new RedirectAttributesModelMap());
    }

    private void ouvrirBon() {
        spring.getBean(BonCommandeController.class).afficherBonCommande("BC9", new ExtendedModelMap(), new RedirectAttributesModelMap());
    }

    private void validerInventaire() {
        spring.getBean(InventaireController.class).valider(8, null, new RedirectAttributesModelMap());
    }

    /** L'accès est ouvert : l'appel passe la sécurité (il peut échouer ensuite, les services étant simulés). */
    private static void ouvert(Runnable appel) {
        try {
            appel.run();
        } catch (AccessDeniedException e) {
            fail("Accès refusé");
        } catch (RuntimeException ignore) {
            // service simulé
        }
    }

    @Test
    void sansInterimToutEstFerme() {
        assertThrows(AccessDeniedException.class, this::valider);
        assertThrows(AccessDeniedException.class, this::ouvrirBon);
        assertThrows(AccessDeniedException.class, this::validerInventaire);
    }

    @Test
    void parInterimLesEcransDeDecisionSontOuverts() {
        when(bons.etapesParInterim(u)).thenReturn(List.of(EtapeValidation.SG));
        when(bons.consulteParInterim(any(), any())).thenReturn(true);
        when(inventaires.remplaceUnValideur(u)).thenReturn(true);
        ouvert(this::valider);
        ouvert(this::ouvrirBon);
        ouvert(this::validerInventaire);
        // Le reste des écrans du stock demeure réservé aux Moyens Généraux
        assertThrows(AccessDeniedException.class,
                () -> spring.getBean(InventaireController.class).feuille(8, new ExtendedModelMap()));
    }

    @Test
    void lAuditNeDecidePasParInterim() {
        when(bons.etapesParInterim(u)).thenReturn(List.of(EtapeValidation.SG));
        when(inventaires.remplaceUnValideur(u)).thenReturn(true);
        connecter("ROLE_AUDIT");
        assertThrows(AccessDeniedException.class, this::valider);
        assertThrows(AccessDeniedException.class, this::validerInventaire);
    }
}
