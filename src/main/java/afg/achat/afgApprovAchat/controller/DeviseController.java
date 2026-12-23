package afg.achat.afgApprovAchat.controller;

import afg.achat.afgApprovAchat.model.util.Devise;
import afg.achat.afgApprovAchat.service.util.CoursIndicatifService;
import afg.achat.afgApprovAchat.service.util.CoursOfficielService;
import afg.achat.afgApprovAchat.service.util.PropositionCoursService;
import afg.achat.afgApprovAchat.service.util.DeviseService;
import afg.achat.afgApprovAchat.service.util.FormatNumber;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Controller
@RequestMapping("/devise")
public class DeviseController {
    @Autowired
    DeviseService deviseService;
    @Autowired
    CoursIndicatifService coursIndicatifService;
    @Autowired
    CoursOfficielService coursOfficielService;
    @Autowired
    PropositionCoursService propositionCoursService;

    @PreAuthorize("hasAnyRole('ADMIN','FINANCE','FINANCE_CONSULT','MOYENS_GENERAUX','AUDIT')")
    @GetMapping("/devise-pages")
    public String goToDevisePage(Model model, HttpServletRequest request) {

        Devise[] listeDevises = deviseService.getAllDevises();
        List<Devise> etrangeres = Arrays.stream(listeDevises)
                .filter(d -> !Devise.CODE_REFERENCE.equalsIgnoreCase(d.getAcronyme()))
                .sorted(Comparator.comparing(Devise::getAcronyme, String.CASE_INSENSITIVE_ORDER))
                .toList();

        LocalDate aujourdhui = LocalDate.now();
        Map<Integer, Long> joursDepuisMaj = new HashMap<>();
        for (Devise d : etrangeres) {
            if (d.getDateMiseAJour() != null) {
                joursDepuisMaj.put(d.getId(),
                        ChronoUnit.DAYS.between(d.getDateMiseAJour().toLocalDate(), aujourdhui));
            }
        }
        Map<Integer, Boolean> coursValides = new HashMap<>();
        etrangeres.forEach(d -> coursValides.put(d.getId(), coursOfficielService.estValide(d)));

        model.addAttribute("peutModifier",
                request.isUserInRole("ROLE_ADMIN") || request.isUserInRole("ROLE_FINANCE"));
        model.addAttribute("devises", listeDevises);
        model.addAttribute("devisesEtrangeres", etrangeres);
        model.addAttribute("deviseReference", deviseService.getDeviseReference());
        model.addAttribute("joursDepuisMaj", joursDepuisMaj);
        model.addAttribute("validiteJoursOuvres", coursOfficielService.getValiditeJoursOuvres());
        model.addAttribute("coursValides", coursValides);
        model.addAttribute("coursAnciens", coursValides.values().stream().filter(v -> !v).count());
        model.addAttribute("derniereMaj", etrangeres.stream()
                .map(Devise::getDateMiseAJour).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null));
        if (!model.containsAttribute("devise")) {
            model.addAttribute("devise", new Devise());
        }

        return "devise/devise-saisie-liste";
    }

    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("save-devise")
    public String insertDevise(@RequestParam(name = "acronyme") String acronyme,
                               @RequestParam(name = "designation") String designation,
                               @RequestParam(name = "coursAriary", required = false) String coursAriary,
                               RedirectAttributes redirectAttributes) {
        try {
            String code = acronyme == null ? "" : acronyme.trim().toUpperCase();
            if (!code.matches("[A-Z]{3}")) {
                throw new IllegalArgumentException("l'acronyme doit être un code de 3 lettres (ex. USD, EUR).");
            }
            if (designation == null || designation.isBlank()) {
                throw new IllegalArgumentException("la désignation est requise.");
            }
            if (deviseService.existeAcronyme(code)) {
                throw new IllegalArgumentException("la devise " + code + " existe déjà.");
            }
            // Cours facultatif : il peut être validé plus tard
            double cours = coursAriary == null || coursAriary.isBlank() ? 0 : lireCours(coursAriary);

            Devise devise = new Devise();
            devise.setAcronyme(code);
            devise.setDesignation(designation.trim());
            devise.setCoursAriary(String.valueOf(cours));
            if (cours > 0) devise.setDateMiseAJour(String.valueOf(LocalDateTime.now()));
            deviseService.insertDevise(devise);
            redirectAttributes.addFlashAttribute("ok", "Devise " + devise.getDesignation()
                    + " (" + devise.getAcronyme() + ") ajoutée"
                    + (cours > 0 ? " : 1 " + code + " = " + FormatNumber.cours(cours) + " MGA."
                                 : ", sans cours pour l'instant."));
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("ko", "Erreur lors de l'ajout de la devise : " + e.getMessage());
        }
        return "redirect:/devise/devise-pages";
    }

    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/modifier-cours")
    public String modifierCoursDevise(@RequestParam(name = "idDevise") String idDevise,
                                      @RequestParam(name = "coursAriary") String coursAriary,
                                      RedirectAttributes redirectAttributes) {
        try {
            if (idDevise == null || idDevise.isBlank()) {
                throw new IllegalArgumentException("l'identifiant de la devise est requis.");
            }
            double cours = lireCours(coursAriary);
            Devise deviseModifier = deviseService.modifierDevise(Integer.parseInt(idDevise.trim()), String.valueOf(cours));
            redirectAttributes.addFlashAttribute("ok", "Cours " + deviseModifier.getAcronyme() + " mis à jour : 1 "
                    + deviseModifier.getAcronyme() + " = "
                    + FormatNumber.cours(deviseModifier.getCoursAriary()) + " MGA" + ".");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("ko", "Erreur lors de la modification du cours : " + e.getMessage());
        }
        return "redirect:/devise/devise-pages";
    }

    /** La Finance valide le cours proposé automatiquement : il devient officiel. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/valider-cours")
    public String validerCours(@RequestParam int idDevise, @RequestParam double coursPropose,
                               RedirectAttributes redirectAttributes) {
        try {
            Devise d = deviseService.validerProposition(idDevise, coursPropose);
            redirectAttributes.addFlashAttribute("ok", "Cours validé : 1 " + d.getAcronyme() + " = "
                    + FormatNumber.cours(d.getCoursAriary()) + " MGA.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("ko", "Cours non validé : " + e.getMessage());
        }
        return "redirect:/devise/devise-pages";
    }

    /** Relance la mise à jour automatique du matin : les cours lus deviennent officiels. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/proposer-cours")
    public String proposerCours(RedirectAttributes redirectAttributes) {
        try {
            PropositionCoursService.Resultat r = propositionCoursService.proposer();
            StringBuilder message = new StringBuilder(r.misesAJour().isEmpty()
                    ? "Aucun cours mis à jour." : "Cours mis à jour : " + String.join(", ", r.misesAJour()) + ".");
            if (!r.dejaAJour().isEmpty()) {
                message.append(" Déjà mis à jour aujourd'hui : ").append(String.join(", ", r.dejaAJour())).append(".");
            }
            if (!r.nonPubliees().isEmpty()) {
                message.append(" À saisir (non publiés par la source) : ").append(String.join(", ", r.nonPubliees())).append(".");
            }
            redirectAttributes.addFlashAttribute("ok", message.toString());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("ko", "Cours non récupérés : " + e.getMessage()
                    + " Vous pouvez les saisir.");
        }
        return "redirect:/devise/devise-pages";
    }

    /**
     * Cours indicatif d'une devise lu sur une API publique, pour pré-remplir la saisie.
     * Rien n'est enregistré : l'utilisateur valide le cours lui-même.
     */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @GetMapping("/cours-indicatif/{acronyme}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> coursIndicatif(@PathVariable String acronyme) {
        Map<String, Object> corps = new LinkedHashMap<>();
        try {
            CoursIndicatifService.CoursIndicatif c = coursIndicatifService.coursIndicatif(acronyme);
            corps.put("devise", c.devise());
            corps.put("coursAriary", c.coursAriary());
            corps.put("dateSource", c.dateSource() == null ? null
                    : c.dateSource().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")));
            corps.put("source", c.source());
            return ResponseEntity.ok(corps);
        } catch (IllegalArgumentException e) {
            corps.put("message", e.getMessage());
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(corps);
        } catch (Exception e) {
            corps.put("message", e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(corps);
        }
    }

    /** Cours saisi (virgule ou point décimal, espaces tolérés), strictement positif. */
    static double lireCours(String coursAriary) {
        if (coursAriary == null || coursAriary.isBlank()) {
            throw new IllegalArgumentException("le cours en Ariary est requis.");
        }
        double cours;
        try {
            cours = Double.parseDouble(coursAriary.replaceAll("[\\s\\u00A0\\u202F]", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("le cours en Ariary est invalide.");
        }
        if (!(cours > 0) || Double.isInfinite(cours)) {
            throw new IllegalArgumentException("le cours en Ariary doit être supérieur à 0.");
        }
        return cours;
    }
}
