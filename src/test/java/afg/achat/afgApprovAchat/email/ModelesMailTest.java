package afg.achat.afgApprovAchat.email;

import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Rend chaque modèle de mail avec l'habillage commun (fragment/email.html), sans Spring ni envoi.
 * Les rendus sont écrits dans target/apercu-mails, à ouvrir dans un navigateur.
 */
class ModelesMailTest {

    private static final Path APERCU = Path.of("target", "apercu-mails");
    private static final String LIEN = "http://localhost/AFG-approv-achat/lien";
    private static final SpringTemplateEngine MOTEUR = new SpringTemplateEngine();

    /** Un rendu : modèle, variante éventuelle et variables. */
    record Cas(String modele, String variante, Map<String, Object> props) {
        @Override
        public String toString() {
            return modele + variante;
        }
    }

    /** Même forme que DemandeCompteService.Changement. */
    public record Changement(String libelle, String avant, String apres) {
        public String getLibelle() { return libelle; }
        public String getAvant() { return avant; }
        public String getApres() { return apres; }
    }

    @BeforeAll
    static void preparer() throws IOException {
        ClassLoaderTemplateResolver modeles = new ClassLoaderTemplateResolver();
        modeles.setPrefix("templates/");
        modeles.setSuffix(".html");
        modeles.setCharacterEncoding("UTF-8");
        MOTEUR.setTemplateResolver(modeles);
        Files.createDirectories(APERCU);
    }

    private static Utilisateur personne(String prenom, String nom) {
        Utilisateur u = new Utilisateur();
        u.setPrenom(prenom);
        u.setNom(nom);
        return u;
    }

    private static Map<String, Object> props(Object... clesValeurs) {
        Map<String, Object> p = new HashMap<>();
        p.put("id", "DA-0042");
        p.put("demandeur", personne("Dina", "DEMANDEUR"));
        p.put("destinataire", personne("Alix", "DESTINATAIRE"));
        p.put("validateur", personne("Camille", "VALIDEUR"));
        p.put("etape", "Validation N+1");
        p.put("prochaineEtape", "Moyens Généraux");
        p.put("dateDemande", "08/12/2026 09:15");
        p.put("dateDecision", "08/12/2026 14:30");
        for (int i = 0; i < clesValeurs.length; i += 2) p.put((String) clesValeurs[i], clesValeurs[i + 1]);
        return p;
    }

    private static Mission mission(boolean complete) {
        Mission m = new Mission();
        m.setId("MS00000012");
        m.setMissionnaire(personne(null, "MISSIONNAIRE"));
        m.setDestination("Toamasina");
        m.setObjet("Contrôle de l'agence");
        m.setDateDepartAller(LocalDate.of(2026, 12, 14));
        m.setDateArriveeRetour(LocalDate.of(2026, 12, 18));
        if (complete) {
            Devise d = new Devise();
            d.setAcronyme("MGA");
            m.setDevise(d);
            m.setNumeroOm("0007/2026");
            m.setNbJours(5);
            m.setTauxJournalier(new BigDecimal("150000"));
            m.setMontantPerDiem(new BigDecimal("750000"));
        }
        return m;
    }

    static Stream<Cas> cas() {
        Utilisateur maker = personne("Morgan", "MAKER");
        Utilisateur checker = personne("Charlie", "CHECKER");
        String commentaire = "Merci de joindre le devis signé.";
        return Stream.of(
                new Cas("demandeSaved", "", props("Validateur", personne("Camille", "VALIDEUR"))),
                new Cas("demandeSaved", "-sans-superieur", props("Validateur", null)),
                new Cas("validSup", "", props("lienValidation", LIEN)),
                new Cas("notificationValidateur", "", props("lienValidation", LIEN)),
                new Cas("validSup", "-interim", props("lienValidation", LIEN, "titulaire", maker)),
                new Cas("notificationValidateur", "-codep", props("lienValidation", LIEN, "envoiCodep", true)),
                new Cas("notificationValidateur", "-interim", props("lienValidation", LIEN, "titulaire", maker)),
                new Cas("interimDebut", "", props("titulaire", maker, "dateFin", "08/01/2027", "nombre", 25L,
                        "demandes", List.of(Map.of("id", "DM1", "demandeur", "Camille EXEMPLE", "etape", "Validation D.F.C.")),
                        "lien", LIEN)),
                new Cas("interimDebut", "-autres", props("titulaire", maker, "dateFin", "08/01/2027", "nombre", 0L,
                        "demandes", List.of(), "autres", List.of("2 bon(s) de commande à valider"), "lien", LIEN)),
                new Cas("demandeValid", "", props("commentaire", commentaire)),
                new Cas("refusDemande", "", props("commentaire", commentaire)),
                new Cas("annulationDemande", "", props("auteur", checker, "motif", "Projet abandonné.",
                        "dateAnnulation", "12/12/2026 10:00")),
                new Cas("paiementTransmisFinance", "", props("transmetteur", maker, "montant", "1 250 000 MGA",
                        "dateTransmission", "08/12/2026 10:00", "commentaire", commentaire, "lienFiche", LIEN)),
                new Cas("annulationAConfirmer", "", props("auteur", checker, "montant", "1 250 000 MGA",
                        "dateTransmission", "08/12/2026 10:00", "motif", "Projet abandonné.", "lienFiche", LIEN)),
                new Cas("annulationRefusee", "", props("auteur", checker, "motif", "Virement déjà envoyé.",
                        "lienFiche", LIEN)),
                new Cas("paiementEffectue", "", props("payeur", maker, "montant", "1 250 000 MGA",
                        "datePaiement", "08/12/2026 16:00", "commentaire", null, "lienFiche", LIEN)),
                new Cas("coursAValider", "", props("devise", "USD", "designation", "Dollar américain", "lien", LIEN)),
                new Cas("inventaireSoumis", "", props("maker", maker, "reference", "INV-2026-0001",
                        "perimetre", "Inventaire complet", "lignes", 120, "ecarts", 4L,
                        "dateSoumission", "08/12/2026 11:00", "lien", LIEN)),
                new Cas("inventaireSoumis", "-interim", props("titulaire", checker, "maker", maker, "reference", "INV-2026-0001",
                        "perimetre", "Inventaire complet", "lignes", 120, "ecarts", 4L,
                        "dateSoumission", "08/12/2026 11:00", "lien", LIEN)),
                new Cas("inventaireDecision", "-valide", props("valide", true, "checker", checker, "motif", null,
                        "reference", "INV-2026-0001", "perimetre", "Inventaire complet", "lien", LIEN)),
                new Cas("inventaireDecision", "-renvoye", props("valide", false, "checker", null, "motif", "Recompter le papier A4.",
                        "reference", "INV-2026-0001", "perimetre", "Inventaire complet", "lien", LIEN)),
                new Cas("compteDemandeSoumise", "", props("maker", maker, "type", "Modification", "compte", "Dina DEMANDEUR",
                        "creation", false, "lienDemandes", LIEN,
                        "changements", List.of(new Changement("Rôles", null, "MAKER"), new Changement("Statut", "Inactif", "Actif")))),
                new Cas("compteDemandeDecision", "-validee", props("maker", maker, "checker", checker, "validee", true,
                        "type", "Modification", "compte", "Dina DEMANDEUR", "motif", null, "lienDemandes", LIEN)),
                new Cas("compteDemandeDecision", "-rejetee", props("maker", maker, "checker", checker, "validee", false,
                        "type", "Modification", "compte", "Dina DEMANDEUR", "motif", "Rôle non justifié.", "lienDemandes", LIEN)),
                new Cas("interimSoumis", "", props("declarant", maker, "titulaire", maker, "interimaire", checker,
                        "periode", "du 28/12/2026 au 08/01/2027", "droits", "D.F.C.", "motif", "Congé annuel", "lien", LIEN)),
                new Cas("interimSuite", "-valide", props("ton", "ok", "statut", "Validé", "message", "Un intérim a été validé.",
                        "titulaire", maker, "interimaire", checker, "periode", "du 28/12/2026 au 08/01/2027",
                        "auteur", checker, "motif", null, "lien", LIEN)),
                new Cas("interimSuite", "-revoque", props("ton", "ko", "statut", "Révoqué", "message", "L'intérim a pris fin.",
                        "titulaire", maker, "interimaire", checker, "periode", "du 28/12/2026 au 08/01/2027",
                        "auteur", checker, "motif", "Retour anticipé", "lien", LIEN)),
                new Cas("missionCircuit", "", props("mission", mission(true), "acteur", checker, "commentaire", commentaire,
                        "message", "La Finance a enregistré un paiement du per diem.", "lien", LIEN)),
                new Cas("missionCircuit", "-interim", props("titulaire", checker, "mission", mission(false), "acteur", null,
                        "commentaire", null, "message", "Valider la mission (DRH).", "lien", LIEN)),
                new Cas("missionCircuit", "-a-valider", props("mission", mission(false), "acteur", null, "commentaire", null,
                        "message", "Valider la mission (DRH).", "lien", LIEN)));
    }

    private static String rendre(Cas cas) {
        Context contexte = new Context();
        contexte.setVariables(cas.props());
        return MOTEUR.process("email/" + cas.modele(), contexte);
    }

    @ParameterizedTest
    @MethodSource("cas")
    void leModeleEstRenduAvecLHabillage(Cas cas) throws IOException {
        String html = rendre(cas);
        // Aperçu : le logo, joint au mail lors de l'envoi, est intégré à la page
        byte[] logo = Files.readAllBytes(Path.of("src/main/resources/static/img/logo_afg_email.png"));
        Files.writeString(APERCU.resolve(cas + ".html"), html.replace("cid:signature-image",
                "data:image/png;base64," + Base64.getEncoder().encodeToString(logo)));

        assertTrue(html.contains("cid:signature-image"), "logo absent");
        assertTrue(html.contains("Message automatique"), "pied de mail absent");
        assertTrue(html.contains("Bonjour "), "contenu absent");
        assertFalse(html.contains(" th:") || html.contains("<th:"), "attribut Thymeleaf non traité");
        assertFalse(html.contains("null"), "valeur vide affichée");
        boolean avecLien = cas.props().containsValue(LIEN);
        assertEquals(avecLien, html.contains("href=\"" + LIEN + "\""), "lien de l'action");
        for (String cle : List.of("commentaire", "motif")) {
            Object texte = cas.props().get(cle);
            if (texte != null) assertTrue(html.contains(texte.toString()), cle + " absent");
        }
    }

    @Test
    void leValideurSuivantEstLeDestinataireDuMail() {
        String html = rendre(new Cas("notificationValidateur", "", props("lienValidation", LIEN)));
        assertTrue(html.contains("Bonjour Alix DESTINATAIRE,"));
        assertFalse(html.contains("Votre demande"));
    }

    @Test
    void lEnvoiAuCodepNEstPasPresenteCommeUneValidation() {
        String html = rendre(new Cas("notificationValidateur", "", props("lienValidation", LIEN, "envoiCodep", true)));
        assertTrue(html.contains("envoyée au Comité de dépense") && html.contains("Envoyée par"));
        assertFalse(html.contains("Validée par") || html.contains("a été validée"));
    }

    @Test
    void tousLesModelesSontCouverts() throws IOException {
        Set<String> couverts = cas().map(Cas::modele).collect(Collectors.toSet());
        // mail-config est un écran de l'application, pas un mail
        String[] fichiers = Path.of("src/main/resources/templates/email").toFile().list();
        assertNotNull(fichiers);
        Set<String> modeles = Arrays.stream(fichiers).map(f -> f.replace(".html", ""))
                .filter(f -> !f.equals("mail-config")).collect(Collectors.toSet());
        assertEquals(modeles, couverts);
    }
}
