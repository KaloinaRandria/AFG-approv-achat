package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.perdiem.Civilite;
import afg.achat.afgApprovAchat.model.perdiem.EtapeMission;
import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.service.perdiem.CalculPerDiem;
import afg.achat.afgApprovAchat.service.perdiem.MissionService;
import afg.achat.afgApprovAchat.service.perdiem.MissionService.Calcul;
import afg.achat.afgApprovAchat.service.perdiem.MissionWorkflowService;
import afg.achat.afgApprovAchat.service.perdiem.MissionReglementService;
import afg.achat.afgApprovAchat.model.perdiem.PaiementMission;
import afg.achat.afgApprovAchat.model.perdiem.ValidationMission;
import afg.achat.afgApprovAchat.service.interim.DroitDecision;
import org.springframework.util.StringUtils;
import org.springframework.data.domain.PageImpl;
import java.time.format.DateTimeFormatter;
import java.util.List;
import afg.achat.afgApprovAchat.service.perdiem.ReferentielMissionService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Missions (ordre de mission et per diem), lot 2 : liste, saisie du brouillon, soumission, fiche.
 * La liste et la fiche sont ouvertes à tout utilisateur connecté (chacun consulte ses missions) ;
 * la saisie est réservée au RH MAKER et à l'administrateur. Les droits sont contrôlés dans
 * {@link MissionService}. Le paramétrage (barème, référentiels) reste sous /perdiem.
 */
@Controller
@RequestMapping("/mission")
@RequiredArgsConstructor
public class MissionController {

    private static final int TAILLE_PAGE = 20;

    private static final DateTimeFormatter DATE_LONGUE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH);

    private final MissionService missionService;
    private final MissionWorkflowService workflowService;
    private final MissionReglementService reglementService;
    private final ReferentielMissionService referentielService;
    private final UtilisateurService utilisateurService;

    /** Champs du formulaire de saisie (dates au format ISO des champs {@code type="date"}). */
    @Data
    public static class MissionForm {
        String id;
        Integer idMissionnaire;
        Civilite civilite;
        Integer idCategorie;
        String villeDepart = Mission.VILLE_DEPART_PAR_DEFAUT;
        String destination;
        Integer idZone;
        String objet;
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDepartAller;
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateArriveeAller;
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDepartRetour;
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateArriveeRetour;
        Integer idTransport;
        Integer idCentreBudgetaire;

        MissionService.Saisie saisie() {
            return new MissionService.Saisie(idMissionnaire, civilite, idCategorie, villeDepart, destination, idZone, objet,
                    dateDepartAller, dateArriveeAller, dateDepartRetour, dateArriveeRetour,
                    idTransport, idCentreBudgetaire);
        }

        static MissionForm de(Mission m) {
            MissionForm f = new MissionForm();
            f.id = m.getId();
            f.idMissionnaire = m.getMissionnaire().getId();
            f.civilite = m.getCivilite();
            f.idCategorie = m.getCategorie() == null ? null : m.getCategorie().getId();
            f.villeDepart = m.getVilleDepart();
            f.destination = m.getDestination();
            f.idZone = m.getZone() == null ? null : m.getZone().getId();
            f.objet = m.getObjet();
            f.dateDepartAller = m.getDateDepartAller();
            f.dateArriveeAller = m.getDateArriveeAller();
            f.dateDepartRetour = m.getDateDepartRetour();
            f.dateArriveeRetour = m.getDateArriveeRetour();
            f.idTransport = m.getTransport() == null ? null : m.getTransport().getId();
            f.idCentreBudgetaire = m.getCentreBudgetaire() == null ? null : m.getCentreBudgetaire().getId();
            return f;
        }
    }

    // ── Liste ────────────────────────────────────────────────────────────────

    @GetMapping({"", "/", "/liste"})
    public String liste(@RequestParam(name = "vue", required = false) String vue,
                        @RequestParam(name = "statut", required = false) EtapeMission statut,
                        @RequestParam(name = "page", defaultValue = "0") int page,
                        HttpServletRequest request, Model model) {
        Authentication auth = auth();
        Utilisateur moi = connecte();
        boolean peutTraiter = !workflowService.etapesATraiter(moi, auth).isEmpty();
        boolean aTraiter = "a_traiter".equals(vue) && peutTraiter;
        boolean toutes = "toutes".equals(vue) && MissionService.peutVoirToutes(auth);
        PageRequest pr = PageRequest.of(Math.max(page, 0), TAILLE_PAGE);
        Page<Mission> missions;
        if (aTraiter) {
            List<Mission> liste = workflowService.aTraiter(moi, auth);
            missions = new PageImpl<>(liste, PageRequest.of(0, Math.max(1, liste.size())), liste.size());
        } else {
            missions = toutes
                    ? missionService.toutes(auth, moi, statut, pr)
                    : missionService.mesMissions(moi, statut, pr);
        }
        model.addAttribute("missions", missions);
        model.addAttribute("vueToutes", toutes);
        model.addAttribute("vueATraiter", aTraiter);
        model.addAttribute("peutTraiter", peutTraiter);
        model.addAttribute("statut", statut);
        model.addAttribute("statuts", EtapeMission.values());
        model.addAttribute("peutVoirToutes", MissionService.peutVoirToutes(auth));
        model.addAttribute("peutSaisir", MissionService.peutSaisir(auth));
        model.addAttribute("moi", moi);
        model.addAttribute("urlPagination", PaginationUrl.sansPage(request));
        return "mission/mission-liste";
    }

    // ── Saisie ───────────────────────────────────────────────────────────────

    @GetMapping("/saisie")
    public String saisie(@RequestParam(name = "id", required = false) String id, Model model, RedirectAttributes ra) {
        Utilisateur moi = connecte();
        if (!MissionService.peutSaisir(auth())) {
            ra.addFlashAttribute("ko", "Seuls les RH (MAKER) saisissent les missions.");
            return "redirect:/mission/liste";
        }
        MissionForm form;
        if (StringUtils.hasText(id)) {
            Mission m = missionService.mission(id);
            if (!MissionService.peutModifier(m, moi, auth())) {
                ra.addFlashAttribute("ko", "Seul l'auteur d'un brouillon peut le modifier.");
                return "redirect:/mission/" + id;
            }
            form = MissionForm.de(m);
        } else {
            form = new MissionForm();
        }
        return afficherSaisie(form, model);
    }

    /** Aperçu du calcul pendant la saisie (JSON). */
    @GetMapping("/calcul")
    @ResponseBody
    public Map<String, Object> calcul(@RequestParam(name = "idMissionnaire", required = false) Integer idMissionnaire,
                                      @RequestParam(name = "idCategorie", required = false) Integer idCategorie,
                                      @RequestParam(name = "idZone", required = false) Integer idZone,
                                      @RequestParam(name = "dateDepartAller", required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate depart,
                                      @RequestParam(name = "dateArriveeRetour", required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate arriveeRetour) {
        Authentication auth = auth();
        Utilisateur moi = connecte();
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Calcul c = missionService.apercu(idMissionnaire, idCategorie, idZone, depart, arriveeRetour, moi, auth);
            r.put("complet", c.estComplet());
            r.put("nbJours", c.nbJours());
            r.put("raison", c.raison());
            if (c.estComplet()) {
                String devise = c.devise().getAcronyme();
                r.put("detail", c.nbJours() + " jour" + (c.nbJours() > 1 ? "s" : "") + " × "
                        + montant(c.taux()) + " " + devise + " = " + montant(c.montant()) + " " + devise);
                r.put("categorie", c.bareme().getCategorie().getLibelle());
                missionService.contreValeur(c.montant(), c.devise()).ifPresent(v -> r.put("contreValeur", v));
            }
            Utilisateur missionnaire = idMissionnaire == null ? null : utilisateurService.getUtilisateurById(idMissionnaire);
            r.put("fonction", MissionService.fonction(missionnaire));
            var proposee = missionService.categorieProposee(missionnaire);
            r.put("categorieProposee", proposee == null ? null : proposee.getLibelle());
            if (depart != null && CalculPerDiem.delaiCourt(LocalDate.now(), depart)) {
                r.put("alerte", "Départ dans moins de " + CalculPerDiem.DELAI_CONSEILLE_JOURS_OUVRES
                        + " jours ouvrés : le circuit de validation risque de ne pas aboutir à temps.");
            }
        } catch (IllegalArgumentException | AccessDeniedException e) {
            r.put("complet", false);
            r.put("raison", e.getMessage());
        }
        return r;
    }

    /** Enregistre le brouillon ; avec {@code action=soumettre}, le soumet ensuite. */
    @PostMapping("/enregistrer")
    public String enregistrer(@ModelAttribute("form") MissionForm form,
                              @RequestParam(name = "action", defaultValue = "enregistrer") String action,
                              Model model, RedirectAttributes ra) {
        Utilisateur moi = connecte();
        if (!MissionService.peutSaisir(auth())) {
            ra.addFlashAttribute("ko", "Seuls les RH (MAKER) saisissent les missions.");
            return "redirect:/mission/liste";
        }
        if (!StringUtils.hasText(form.getId())) {
            form.setId(null);   // champ caché vide : création
        }
        Mission m;
        try {
            m = missionService.enregistrerBrouillon(form.getId(), form.saisie(), moi, auth());
        } catch (IllegalArgumentException | AccessDeniedException e) {
            model.addAttribute("ko", e.getMessage());
            return afficherSaisie(form, model);
        }
        if ("soumettre".equals(action)) {
            return soumettre(m.getId(), ra);
        }
        ra.addFlashAttribute("ok", "Brouillon enregistré.");
        return "redirect:/mission/" + m.getId();
    }

    @PostMapping("/{id}/soumettre")
    public String soumettre(@PathVariable String id, RedirectAttributes ra) {
        try {
            missionService.soumettre(id, connecte(), auth());
            ra.addFlashAttribute("ok", "Mission soumise : en attente de validation par le DRH.");
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
        }
        return "redirect:/mission/" + id;
    }

    @PostMapping("/{id}/supprimer")
    public String supprimer(@PathVariable String id, RedirectAttributes ra) {
        try {
            missionService.supprimer(id, connecte(), auth());
            ra.addFlashAttribute("ok", "Brouillon supprimé.");
            return "redirect:/mission/liste";
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
            return "redirect:/mission/" + id;
        }
    }

    // ── Fiche ────────────────────────────────────────────────────────────────

    @GetMapping("/{id}")
    public String fiche(@PathVariable String id, Model model, RedirectAttributes ra) {
        Utilisateur moi = connecte();
        Mission m;
        try {
            m = consulter(id, moi);
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
            return "redirect:/mission/liste";
        }
        model.addAttribute("mission", m);
        model.addAttribute("peutModifier", MissionService.peutModifier(m, moi, auth()));
        model.addAttribute("alerte", MissionService.alerteDelai(m, LocalDate.now()));
        if (m.estCalculee()) {
            missionService.contreValeur(m.getMontantPerDiem(), m.getDevise()).ifPresent(v -> model.addAttribute("contreValeur", v));
            missionService.contreValeur(m.getTauxJournalier(), m.getDevise()).ifPresent(v -> model.addAttribute("contreValeurTaux", v));
        } else {
            model.addAttribute("raisonCalcul", missionService.calculer(m.getCategorie(), m.getZone(),
                    m.getDateDepartAller(), m.getDateArriveeRetour()).raison());
        }
        // Circuit : historique et décision attendue de l'utilisateur
        var historique = workflowService.historique(m);
        model.addAttribute("historique", historique);
        model.addAttribute("frise", afg.achat.afgApprovAchat.service.perdiem.FriseMission.construire(m, historique));
        DroitDecision droits = workflowService.droits(m, moi, auth());
        boolean peutDecider = droits.autorise() && m.getStatut().estUneValidation();
        model.addAttribute("titulaires", droits.titulaires());
        model.addAttribute("dejaDecide", droits.dejaDecide());
        model.addAttribute("peutDecider", peutDecider);
        model.addAttribute("peutRenvoyer", peutDecider && m.getStatut() == EtapeMission.VALIDATION_DRH);
        model.addAttribute("bloqueParQuatreYeux", !peutDecider && !droits.dejaDecide()
                && MissionWorkflowService.aLeRoleDeLEtape(m, auth()));
        if (peutDecider && m.getStatut() == EtapeMission.VALIDATION_CG) {
            model.addAttribute("centres", missionService.centresBudgetaires());
        }
        // Lot 5 : paiements, décompte de retour, annulation
        LocalDate aujourdhui = LocalDate.now();
        model.addAttribute("aujourdhui", aujourdhui);
        model.addAttribute("paiements", reglementService.paiements(m));
        model.addAttribute("paiementEnAttente", reglementService.paiementEnAttente(m).orElse(null));
        model.addAttribute("peutRegler", MissionReglementService.peutRegler(m, moi, auth())
                && reglementService.paiementEnAttente(m).isPresent());
        model.addAttribute("modesReglement", PaiementMission.ModeReglement.values());
        model.addAttribute("peutRegulariser", MissionReglementService.peutRegulariser(m, moi, auth(), aujourdhui));
        model.addAttribute("peutValiderDecompte", droits.autorise() && m.getStatut() == EtapeMission.REGULARISATION_DRH);
        model.addAttribute("peutAnnuler", MissionReglementService.peutAnnuler(m, moi, auth()));
        if (m.getMontantReel() != null) {
            model.addAttribute("ecart", m.ecartRegularisation());
        }
        return "mission/mission-fiche";
    }

    // ── Lot 5 : paiement, décompte de retour, annulation ─────────────────────

    @PostMapping("/{id}/regler")
    public String regler(@PathVariable String id,
                         @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                         @RequestParam(name = "modeReglement", required = false) PaiementMission.ModeReglement mode,
                         @RequestParam(name = "reference", required = false) String reference,
                         @RequestParam(name = "dateReglement", required = false)
                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateReglement,
                         @RequestParam(name = "commentaire", required = false) String commentaire,
                         RedirectAttributes ra) {
        return action(id, ra, () -> {
            Mission m = reglementService.regler(id, etapeVue, connecte(), auth(), mode, reference, dateReglement, commentaire);
            return "Paiement enregistré. Mission : " + m.getStatut().getLibelle().toLowerCase() + ".";
        });
    }

    @PostMapping("/{id}/decompte")
    public String saisirDecompte(@PathVariable String id,
                                 @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                                 @RequestParam(name = "dateDepartReelle", required = false)
                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate depart,
                                 @RequestParam(name = "dateRetourReelle", required = false)
                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate retour,
                                 @RequestParam(name = "commentaire", required = false) String commentaire,
                                 RedirectAttributes ra) {
        return action(id, ra, () -> {
            Mission m = reglementService.saisirDecompte(id, etapeVue, connecte(), auth(), depart, retour, commentaire);
            return m.getStatut() == EtapeMission.CLOTUREE
                    ? "Décompte conforme : mission clôturée."
                    : "Décompte enregistré : en attente de validation par le DRH.";
        });
    }

    @PostMapping("/{id}/decompte/valider")
    public String validerDecompte(@PathVariable String id,
                                  @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                                  @RequestParam(name = "commentaire", required = false) String commentaire,
                                  @RequestParam(name = "titulaireId", required = false) Integer titulaireId,
                                  RedirectAttributes ra) {
        return action(id, ra, () -> {
            reglementService.validerDecompte(id, etapeVue, connecte(), auth(), commentaire, titulaireId);
            return "Décompte validé : solde à régler par la Finance.";
        });
    }

    @PostMapping("/{id}/decompte/renvoyer")
    public String renvoyerDecompte(@PathVariable String id,
                                   @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                                   @RequestParam(name = "commentaire", required = false) String commentaire,
                                   @RequestParam(name = "titulaireId", required = false) Integer titulaireId,
                                   RedirectAttributes ra) {
        return action(id, ra, () -> {
            reglementService.renvoyerDecompte(id, etapeVue, connecte(), auth(), commentaire, titulaireId);
            return "Décompte renvoyé au RH pour correction.";
        });
    }

    @PostMapping("/{id}/annuler")
    public String annuler(@PathVariable String id,
                          @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                          @RequestParam(name = "motif", required = false) String motif,
                          RedirectAttributes ra) {
        return action(id, ra, () -> {
            reglementService.annuler(id, etapeVue, connecte(), auth(), motif);
            return "Mission annulée.";
        });
    }

    /** Exécute l'action, affiche son message (ok) ou l'erreur (ko), puis revient à la fiche. */
    private static String action(String id, RedirectAttributes ra, java.util.function.Supplier<String> action) {
        try {
            ra.addFlashAttribute("ok", action.get());
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
        }
        return "redirect:/mission/" + id;
    }

    @PostMapping("/{id}/approuver")
    public String approuver(@PathVariable String id,
                            @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                            @RequestParam(name = "commentaire", required = false) String commentaire,
                            @RequestParam(name = "idCentreBudgetaire", required = false) Integer idCentreBudgetaire,
                            @RequestParam(name = "titulaireId", required = false) Integer titulaireId,
                            RedirectAttributes ra) {
        try {
            Mission m = workflowService.approuver(id, etapeVue, connecte(), auth(), commentaire, idCentreBudgetaire, titulaireId);
            ra.addFlashAttribute("ok", m.estEmise()
                    ? "Mission validée : ordre de mission n° " + m.getNumeroOm() + " émis."
                    : "Mission approuvée : " + m.getStatut().getLibelle().toLowerCase() + ".");
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
        }
        return "redirect:/mission/" + id;
    }

    @PostMapping("/{id}/refuser")
    public String refuser(@PathVariable String id,
                          @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                          @RequestParam(name = "commentaire", required = false) String commentaire,
                          @RequestParam(name = "titulaireId", required = false) Integer titulaireId,
                          RedirectAttributes ra) {
        try {
            workflowService.refuser(id, etapeVue, connecte(), auth(), commentaire, titulaireId);
            ra.addFlashAttribute("ok", "Mission refusée.");
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
        }
        return "redirect:/mission/" + id;
    }

    @PostMapping("/{id}/renvoyer")
    public String renvoyer(@PathVariable String id,
                           @RequestParam(name = "etapeVue", required = false) EtapeMission etapeVue,
                           @RequestParam(name = "commentaire", required = false) String commentaire,
                           @RequestParam(name = "titulaireId", required = false) Integer titulaireId,
                           RedirectAttributes ra) {
        try {
            workflowService.renvoyer(id, etapeVue, connecte(), auth(), commentaire, titulaireId);
            ra.addFlashAttribute("ok", "Mission renvoyée au RH pour correction.");
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
        }
        return "redirect:/mission/" + id;
    }

    // ── Ordre de mission (impression / PDF) ──────────────────────────────────

    @GetMapping("/{id}/ordre-mission")
    public String ordreMission(@PathVariable String id, Model model, RedirectAttributes ra) {
        Mission m;
        try {
            m = consulter(id, connecte());
        } catch (IllegalArgumentException | AccessDeniedException e) {
            ra.addFlashAttribute("ko", e.getMessage());
            return "redirect:/mission/liste";
        }
        if (!m.estEmise()) {
            ra.addFlashAttribute("ko", "L'ordre de mission n'est imprimable qu'après la validation du S.G.");
            return "redirect:/mission/" + id;
        }
        model.addAttribute("mission", m);
        // Ordre validé par intérim : le document nomme la personne remplacée
        workflowService.historique(m).stream()
                .filter(v -> v.getDecision() == ValidationMission.Decision.APPROBATION && v.getEtape() == EtapeMission.VALIDATION_SG)
                .reduce((a, b) -> b).ifPresent(v -> model.addAttribute("signatairePour", v.getTitulaire()));
        model.addAttribute("dateOrdre", m.getDateOrdre().format(DATE_LONGUE));
        return "mission/ordre-mission";
    }

    /** Mission consultable par l'utilisateur, aussi à la place d'une personne absente. */
    private Mission consulter(String id, Utilisateur u) {
        Mission m = missionService.mission(id);
        return workflowService.consulteParInterim(m, u, auth()) ? m : missionService.consulter(id, u, auth());
    }

    // ── Utilitaires ──────────────────────────────────────────────────────────

    private String afficherSaisie(MissionForm form, Model model) {
        Utilisateur missionnaire = form.getIdMissionnaire() == null
                ? null : utilisateurService.getUtilisateurById(form.getIdMissionnaire());
        model.addAttribute("form", form);
        model.addAttribute("fonction", MissionService.fonction(missionnaire));
        model.addAttribute("categorieProposee", missionService.categorieProposee(missionnaire));
        model.addAttribute("utilisateurs", utilisateurService.getUtilisateursActifs());
        model.addAttribute("categories", referentielService.categoriesActives());
        model.addAttribute("civilites", Civilite.values());
        model.addAttribute("zones", referentielService.zonesActives());
        model.addAttribute("transports", missionService.transports());
        model.addAttribute("centres", missionService.centresBudgetaires());
        return "mission/mission-saisie";
    }

    private static String montant(BigDecimal v) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.FRANCE);
        f.setMinimumFractionDigits(0);
        f.setMaximumFractionDigits(2);
        return f.format(v);
    }

    private static Authentication auth() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    private Utilisateur connecte() {
        Utilisateur principal = (Utilisateur) auth().getPrincipal();
        return utilisateurService.getUtilisateurByMail(principal.getMail());
    }
}
