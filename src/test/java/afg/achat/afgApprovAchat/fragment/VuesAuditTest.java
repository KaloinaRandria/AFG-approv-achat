package afg.achat.afgApprovAchat.fragment;

import afg.achat.afgApprovAchat.model.audit.JournalExtraction;
import afg.achat.afgApprovAchat.model.audit.TypeExtraction;
import afg.achat.afgApprovAchat.model.demande.CategorieDepense;
import afg.achat.afgApprovAchat.model.Famille;
import afg.achat.afgApprovAchat.model.fournisseur.Fournisseur;
import afg.achat.afgApprovAchat.model.utilisateur.Poste;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.numerotation.NumerotationService;
import afg.achat.afgApprovAchat.service.numerotation.TypeNumerotation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.expression.DefaultWebSecurityExpressionHandler;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Écrans ouverts à l'audit : menu complet, et aucun bouton d'écriture sur les vues partagées. */
class VuesAuditTest {

    @AfterEach
    void deconnecter() {
        SecurityContextHolder.clearContext();
    }

    private static String rendre(String vue, String role, Map<String, Object> modele) {
        Utilisateur moi = new Utilisateur();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(moi, null, AuthorityUtils.createAuthorityList(role)));

        MockServletContext servlet = new MockServletContext();
        GenericWebApplicationContext spring = new GenericWebApplicationContext(servlet);
        spring.registerBean(DefaultWebSecurityExpressionHandler.class);
        spring.refresh();
        servlet.setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, spring);

        ClassLoaderTemplateResolver modeles = new ClassLoaderTemplateResolver();
        modeles.setPrefix("templates/");
        modeles.setSuffix(".html");
        modeles.setCharacterEncoding("UTF-8");
        SpringTemplateEngine moteur = new SpringTemplateEngine();
        moteur.setTemplateResolver(modeles);
        moteur.addDialect(new SpringSecurityDialect());

        Map<String, Object> variables = new HashMap<>(modele);
        variables.put("currentUri", "/");
        variables.put("menuTypeDemande", "");
        var echange = JakartaServletWebApplication.buildApplication(servlet)
                .buildExchange(new MockHttpServletRequest(servlet), new MockHttpServletResponse());
        return moteur.process(vue, new WebContext(echange, Locale.FRENCH, variables));
    }

    /** L'élément est présent pour le rôle qui gère l'écran, absent pour l'audit. */
    private static void reserve(String vue, String gestionnaire, Map<String, Object> modele,
                                String visibleParTous, String... reserves) {
        String gestion = rendre(vue, gestionnaire, modele);
        String audit = rendre(vue, "ROLE_AUDIT", modele);
        assertTrue(audit.contains(visibleParTous), vue + " : contenu absent pour l'audit");
        for (String r : reserves) {
            assertTrue(gestion.contains(r), vue + " : « " + r + " » absent pour " + gestionnaire);
            assertFalse(audit.contains(r), vue + " : « " + r + " » visible par l'audit");
        }
    }

    @Test
    void menuDeLAudit() {
        String menu = rendre("fragment/sidebar", "ROLE_AUDIT", Map.of());
        for (String lien : List.of("/bon-commande/list", "/demande/paiements-directs", "/bonlivraison/list",
                "/bon-sortie/list", "/stock/etat-stock", "/stock/inventaires", "/famille", "/fournisseur/list",
                "/devise/devise-pages", "/mission/liste?vue=toutes", "/perdiem/bareme", "/perdiem/referentiels",
                "/udm/udm-pages", "/categorie-depense", "/organisation", "/numerotation", "/admin/parametres",
                "/ligne-budgetaire/ligne-budgetaire-pages", "/user/list", "/user/demandes", "/audit/extractions")) {
            assertTrue(menu.contains("href=\"" + lien + "\""), lien);
        }
        for (String lien : List.of("/admin/mail-config", "/bon-commande/manuel/nouveau", "/bon-commande/lignes-a-acheter",
                "/bon-sortie/a-faire", "/article/add", "/fournisseur/add", "/mission/saisie", "/import/import-saisie-page")) {
            assertFalse(menu.contains("href=\"" + lien + "\""), lien);
        }
    }

    @Test
    void familles() {
        Famille f = new Famille("Consommable");
        reserve("famille/famille-liste", "ROLE_MOYENS_GENERAUX",
                Map.of("familles", List.of(f), "nbArticles", Map.of(), "doublons", List.of(List.of(f, f))),
                "Consommable", "/materiel-informatique\"", "/famille/ajouter", "title=\"Renommer\"", "class=\"form-check-input choix-famille\"",
                "btn-outline-warning btn-doublon");
    }

    @Test
    void fournisseurs() {
        Fournisseur f = new Fournisseur();
        f.setNom("FOURNITOUT");
        reserve("fournisseur/fournisseur-liste", "ROLE_MOYENS_GENERAUX",
                Map.of("fournisseurs", new PageImpl<>(List.of(f)), "urlPagination", "/fournisseur/list?", "size", 10),
                "FOURNITOUT", "id=\"peutGererFournisseurs\"", "data-nom=\"FOURNITOUT\"", "href=\"/fournisseur/add\"");
    }

    @Test
    void postes() {
        Poste p = new Poste();
        p.setPoste("Comptable");
        reserve("organisation/organisation", "ROLE_MOYENS_GENERAUX",
                Map.of("onglet", "postes", "postes", List.of(p), "directions", List.of(), "nbParPoste", Map.of(),
                        "incoherents", List.of()),
                "Comptable", "id=\"formRattachement\"", "id=\"tousPostes\"", "form-check-input choix-poste");
    }

    @Test
    void categories() {
        CategorieDepense c = new CategorieDepense();
        c.setId(1);
        c.setLibelle("Sponsoring");
        reserve("categorie/categorie-depense-liste", "ROLE_MOYENS_GENERAUX",
                Map.of("categories", List.of(c), "nbDemandes", Map.of()),
                "Sponsoring", "/activation\"", "/categorie-depense/ajouter", "title=\"Modifier\"");
    }

    @Test
    void numerotationEtParametres() {
        var etat = new NumerotationService.Etat(TypeNumerotation.BON_COMMANDE, 2026, 14, 14, 13, "15122026-14");
        reserve("numerotation/numerotation-saisie", "ROLE_MOYENS_GENERAUX", Map.of("numerotations", List.of(etat)),
                "15122026-14", "name=\"prochain\"");
        reserve("parametre/parametres-documents", "ROLE_ADMIN",
                Map.of("piedDePageSaisi", "CAPITAL", "lignesMax", 6, "longueurLigneMax", 250),
                "readonly", "btn-gradient-blue ms-auto");
    }

    /** Le bouton reprend les filtres de la page, et seul l'audit le voit. */
    @Test
    void boutonExtraction() {
        Map<String, Object> modele = Map.of("fournisseurs", new PageImpl<>(List.of()),
                "urlPagination", "/fournisseur/list?nom=a%26b&amp;size=20", "size", 20);
        String lien = "/audit/extractions/fournisseurs?nom=a%26b";
        assertTrue(rendre("fournisseur/fournisseur-liste", "ROLE_AUDIT", modele).contains(lien));
        assertFalse(rendre("fournisseur/fournisseur-liste", "ROLE_ADMIN", modele).contains("/audit/extractions/fournisseurs"));
    }

    @Test
    void journalDesExtractions() {
        Utilisateur u = new Utilisateur();
        u.setNom("RABE");
        u.setPrenom("Soa");
        var l = new JournalExtraction(1L, LocalDateTime.of(2026, 12, 15, 9, 30), u, TypeExtraction.DOSSIER_DEMANDE,
                "DM00000012", null, 3, "audit-dossier-DM00000012.zip", "abc123");
        String page = rendre("audit/journal-extractions", "ROLE_AUDIT", Map.of("lignes", new PageImpl<>(List.of(l)),
                "types", TypeExtraction.values(), "type", "", "auteur", "", "size", 10, "urlPagination", "/audit/extractions"));
        for (String t : List.of("15/12/2026 09:30", "RABE Soa", "DM00000012", "3 pièce(s)", "abc123")) {
            assertTrue(page.contains(t), t);
        }
    }
}
