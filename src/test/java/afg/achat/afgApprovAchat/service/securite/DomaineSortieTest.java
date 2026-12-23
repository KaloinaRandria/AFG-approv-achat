package afg.achat.afgApprovAchat.service.securite;

import afg.achat.afgApprovAchat.model.Article;
import afg.achat.afgApprovAchat.model.Famille;
import afg.achat.afgApprovAchat.model.demande.DemandeFille;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DomaineSortieTest {

    @Test
    void leDomaineVientDeLaFamilleDeLArticle() {
        assertEquals(DomaineSortie.IT, DomaineSortie.de(article(true)));
        assertEquals(DomaineSortie.MOYENS_GENERAUX, DomaineSortie.de(article(false)));
        // Article sans famille, ligne sans article : Moyens Généraux
        assertEquals(DomaineSortie.MOYENS_GENERAUX, DomaineSortie.de(new Article()));
        assertEquals(DomaineSortie.MOYENS_GENERAUX, DomaineSortie.de(new DemandeFille()));

        DemandeFille ligne = new DemandeFille();
        ligne.setArticle(article(true));
        assertTrue(DomaineSortie.concerne(ligne, Set.of(DomaineSortie.IT)));
        assertFalse(DomaineSortie.concerne(ligne, Set.of(DomaineSortie.MOYENS_GENERAUX)));
        assertFalse(DomaineSortie.concerne(ligne, null));
    }

    @Test
    void domainesGeresParRole() {
        assertEquals(Set.of(DomaineSortie.IT), DomaineSortie.geres(auth("ROLE_IT")));
        assertEquals(Set.of(DomaineSortie.MOYENS_GENERAUX), DomaineSortie.geres(auth("ROLE_MOYENS_GENERAUX")));
        assertEquals(DomaineSortie.TOUS, DomaineSortie.geres(auth("ROLE_IT", "ROLE_MOYENS_GENERAUX")));
        assertTrue(DomaineSortie.geres(auth("ROLE_SG")).isEmpty());
    }

    @Test
    void lAdministrateurVoitToutMaisNeSortQueSesDomaines() {
        assertEquals(DomaineSortie.TOUS, DomaineSortie.visibles(auth("ROLE_ADMIN")));
        assertTrue(DomaineSortie.geres(auth("ROLE_ADMIN")).isEmpty());
        assertEquals(Set.of(DomaineSortie.IT), DomaineSortie.visibles(auth("ROLE_IT")));
    }

    @Test
    void lAuditVoitToutMaisNeSortRien() {
        assertEquals(DomaineSortie.TOUS, DomaineSortie.visibles(auth("ROLE_AUDIT")));
        assertTrue(DomaineSortie.geres(auth("ROLE_AUDIT")).isEmpty());
    }

    private static Article article(boolean informatique) {
        Famille f = new Famille("Famille");
        f.setMaterielInformatique(informatique);
        Article a = new Article();
        a.setFamille(f);
        return a;
    }

    private static Authentication auth(String... roles) {
        return new UsernamePasswordAuthenticationToken("u", "p",
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }
}
