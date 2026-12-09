package afg.achat.afgApprovAchat.fragment;

import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Fragment fragment/pied-de-page : une ligne par ligne du paramètre, rien sans paramètre. */
class PiedDePageFragmentTest {

    private static String rendre(List<String> piedDePage) {
        ClassLoaderTemplateResolver modeles = new ClassLoaderTemplateResolver();
        modeles.setPrefix("templates/");
        modeles.setSuffix(".html");
        modeles.setCharacterEncoding("UTF-8");
        SpringTemplateEngine moteur = new SpringTemplateEngine();
        moteur.setTemplateResolver(modeles);
        Context contexte = new Context();
        contexte.setVariable("piedDePage", piedDePage);
        return moteur.process("fragment/pied-de-page", Set.of("pied-de-page"), contexte);
    }

    @Test
    void uneLigneParLigneSeparees() {
        String html = rendre(List.of("CAPITAL", "SIEGE – BP 103", "RCS"));

        assertTrue(html.contains("class=\"pied\""), html);
        assertTrue(html.contains("<span>CAPITAL</span><br><span>SIEGE – BP 103</span><br><span>RCS</span>"), html);
        assertFalse(html.contains("<span>RCS</span><br>"), html); // pas de saut après la dernière ligne
    }

    @Test
    void rienSansPiedDePage() {
        assertFalse(rendre(List.of()).contains("pied"));
        assertFalse(rendre(null).contains("pied"));
    }
}
