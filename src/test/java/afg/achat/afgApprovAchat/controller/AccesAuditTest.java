package afg.achat.afgApprovAchat.controller;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/** Le rôle AUDIT consulte tous les domaines, mais aucune écriture ne lui est ouverte. */
class AccesAuditTest {

    private static List<Class<?>> controleurs() throws Exception {
        var scan = new ClassPathScanningCandidateComponentProvider(false);
        scan.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        List<Class<?>> classes = new ArrayList<>();
        for (var b : scan.findCandidateComponents("afg.achat.afgApprovAchat.controller")) {
            classes.add(Class.forName(b.getBeanClassName()));
        }
        assertTrue(classes.size() > 20, "Contrôleurs non trouvés");
        return classes;
    }

    private static boolean citeAudit(PreAuthorize p) {
        return p != null && p.value().contains("AUDIT");
    }

    @Test
    void auditSeulementSurDesLectures() throws Exception {
        for (Class<?> c : controleurs()) {
            // Sur la classe, AUDIT s'étendrait à toutes les écritures
            assertFalse(citeAudit(c.getAnnotation(PreAuthorize.class)), c.getSimpleName());
            for (Method m : c.getDeclaredMethods()) {
                if (!citeAudit(m.getAnnotation(PreAuthorize.class))) continue;
                RequestMapping r = AnnotatedElementUtils.findMergedAnnotation(m, RequestMapping.class);
                assertNotNull(r, c.getSimpleName() + "." + m.getName());
                assertArrayEquals(new RequestMethod[]{RequestMethod.GET}, r.method(), c.getSimpleName() + "." + m.getName());
            }
        }
    }

    @Test
    void ecransOuvertsALAudit() throws Exception {
        Set<String> ouverts = new TreeSet<>();
        for (Class<?> c : controleurs()) {
            if (Arrays.stream(c.getDeclaredMethods()).anyMatch(m -> citeAudit(m.getAnnotation(PreAuthorize.class)))) {
                ouverts.add(c.getSimpleName().replace("Controller", ""));
            }
        }
        // Demandes, paiements directs et missions : contrôlés dans le code, pas par annotation
        assertEquals(new TreeSet<>(Set.of("Api", "Audit", "BonCommande", "BonLivraison", "BonSortie", "CategorieDepense", "Devise",
                "Extraction", "Famille", "Fournisseur", "Interim", "Inventaire", "LigneBudgetaire", "Numerotation", "Organisation",
                "ParametreApplication", "PerDiem", "Stock", "Udm", "Utilisateur")), ouverts);
    }
}
