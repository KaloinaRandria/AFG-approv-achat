package afg.achat.afgApprovAchat.fragment;

import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.EtapeValidation;
import afg.achat.afgApprovAchat.model.bonCommande.BonCommandeMere.StatutBonCommande;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.model.stock.inventaire.Inventaire;
import afg.achat.afgApprovAchat.model.stock.inventaire.InventaireEvenement;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.bonCommande.FriseBonCommande;
import afg.achat.afgApprovAchat.service.perdiem.FriseMission;
import afg.achat.afgApprovAchat.service.stock.InventaireService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Fiches décidées par intérim : le titulaire est envoyé avec la décision, puis affiché. */
class VuesInterimTest {

    private static final String TITULAIRE_ENVOYE = "name=\"titulaireId\" value=\"20\"";
    private final Utilisateur titulaire = personne(20, "TITULAIRE");
    private final Utilisateur remplacant = personne(21, "REMPLACANT");

    private static Utilisateur personne(int id, String nom) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom(nom);
        u.setPrenom("Alex");
        return u;
    }

    @AfterEach
    void deconnecter() {
        SecurityContextHolder.clearContext();
    }

    private String ficheBon(BonCommandeMere bc, boolean decide, boolean dejaDecide) {
        Map<String, Object> m = new HashMap<>(Map.of("bonCommandeMere", bc, "lignes", List.of(), "lignesImprimees", List.of(),
                "bonsLivraison", List.of(), "frise", FriseBonCommande.construire(bc)));
        m.putAll(Map.of("peutModifier", false, "peutSoumettre", false, "peutValider", decide, "dejaDecide", dejaDecide,
                "titulaires", decide ? List.of(titulaire) : List.of(), "voitTousLesBons", false,
                "peutReceptionner", false, "peutSolder", false));
        for (String montant : List.of("montantHT", "montantRemise", "montantHTRemise", "montantTVA", "montantTTC")) m.put(montant, 0.0);
        return VuesAuditTest.rendre("bc/bon-commande-fiche", "ROLE_USER", m);
    }

    @Test
    void bonDeCommande() {
        BonCommandeMere bc = new BonCommandeMere();
        bc.setStatut(StatutBonCommande.EN_ATTENTE_VALIDATION);
        bc.setEtapeValidation(EtapeValidation.MG);
        String fiche = ficheBon(bc, true, false);
        // Une fois pour valider, une fois pour rejeter
        assertEquals(3, fiche.split(TITULAIRE_ENVOYE, -1).length);
        assertTrue(fiche.contains("id=\"modalValider\""));
        assertFalse(fiche.contains("href=\"/bon-commande/list\""));

        bc.setEtapeValidation(EtapeValidation.SG);
        bc.setValideMgPar(remplacant);
        bc.setValideMgPour(titulaire);
        bc.setDateValidationMg(LocalDateTime.now());
        String suite = ficheBon(bc, false, true);
        assertTrue(suite.contains("par intérim de Alex TITULAIRE"));
        assertTrue(suite.contains("une autre personne doit prendre cette décision"));
        assertFalse(suite.contains("titulaireId"));
    }

    @Test
    void inventaire() {
        Inventaire inv = new Inventaire();
        inv.setId(8);
        inv.setReference("INV-2026-0008");
        inv.setStatut(Inventaire.Statut.SOUMIS);
        inv.setCreePar(personne(1, "AUTEUR"));
        inv.setDateOuverture(LocalDateTime.now());
        Map<String, Object> m = new HashMap<>(Map.of("inv", inv, "synthese", InventaireService.Synthese.VIDE, "peutCompter", false,
                "peutDecider", true, "titulaires", List.of(titulaire), "voitTousLesInventaires", false, "peutAnnuler", false,
                "estValideur", false, "roleChecker", "MOYENS_GENERAUX + CHECKER", "stocksActuels", Map.of()));
        m.put("ecartsSansJustification", 0L);
        assertEquals(3, VuesAuditTest.rendre("stock/inventaire-fiche", "ROLE_USER", m).split(TITULAIRE_ENVOYE, -1).length);

        inv.setStatut(Inventaire.Statut.VALIDE);
        inv.setValidePar(remplacant);
        inv.setDateCloture(LocalDateTime.now());
        inv.getEvenements().add(new InventaireEvenement(inv, InventaireEvenement.Action.VALIDATION, remplacant, titulaire, null));
        m.put("peutDecider", false);
        String fiche = VuesAuditTest.rendre("stock/inventaire-fiche", "ROLE_USER", m);
        // Synthèse et journal
        assertEquals(3, fiche.split("par intérim de Alex TITULAIRE", -1).length);
    }

    @Test
    void mission() {
        Mission mission = new Mission();
        mission.setId("MS00000007");
        mission.setMissionnaire(personne(1, "MISSIONNAIRE"));
        mission.setSaisiPar(personne(2, "SAISIE"));
        mission.setDestination("TULEAR");
        mission.setObjet("Contrôle");
        var zone = new afg.achat.afgApprovAchat.model.perdiem.ZoneMission();
        zone.setLibelle("Province");
        mission.setZone(zone);
        var transport = new afg.achat.afgApprovAchat.model.util.Transport();
        mission.setTransport(transport);
        var categorie = new afg.achat.afgApprovAchat.model.perdiem.CategoriePersonnel();
        mission.setCategorie(categorie);
        var devise = new afg.achat.afgApprovAchat.model.util.Devise();
        devise.setAcronyme("MGA");
        mission.setDevise(devise);
        mission.setNbJours(3);
        mission.setTauxJournalier(new java.math.BigDecimal("150000"));
        mission.setMontantPerDiem(new java.math.BigDecimal("450000"));
        mission.setStatut(EtapeMission.VALIDATION_CG);
        mission.setDateDepartAller(LocalDate.now().plusDays(3));
        mission.setDateDepartRetour(LocalDate.now().plusDays(5));
        List<ValidationMission> historique = List.of(new ValidationMission(mission, EtapeMission.VALIDATION_DRH,
                ValidationMission.Decision.APPROBATION, remplacant, titulaire, null));
        Map<String, Object> m = new HashMap<>(Map.of("mission", mission, "historique", historique,
                "frise", FriseMission.construire(mission, historique), "titulaires", List.of(titulaire), "dejaDecide", false,
                "peutDecider", true, "peutRenvoyer", false, "bloqueParQuatreYeux", false, "centres", List.of(),
                "paiements", List.of()));
        m.putAll(Map.of("aujourdhui", LocalDate.now(), "peutModifier", false, "peutRegler", false, "peutRegulariser", false,
                "peutValiderDecompte", false, "peutAnnuler", false));
        String fiche = VuesAuditTest.rendre("mission/mission-fiche", "ROLE_USER", m);
        assertTrue(fiche.contains(TITULAIRE_ENVOYE));
        assertTrue(fiche.contains("par intérim de TITULAIRE Alex"));
    }
}
