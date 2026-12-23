package afg.achat.afgApprovAchat.service.interim;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.interim.Interim;
import afg.achat.afgApprovAchat.model.interim.Interim.Etat;
import afg.achat.afgApprovAchat.model.interim.Interim.Statut;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.interim.InterimRepo;
import afg.achat.afgApprovAchat.repository.utilisateur.UtilisateurRepo;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Intérim des validations : déclaration, validation, refus et révocation (plan {@code docs/plan-interim.md}).
 *
 * <p>Le titulaire déclare le sien ; IT + MAKER en déclare un pour une absence imprévue. IT + CHECKER
 * valide ou refuse, quatre yeux compris : ni le déclarant, ni le titulaire, ni l'intérimaire (sauf
 * administrateur, comme partout). Un intérim ne transmet que des droits de validation.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InterimService {

    static final ZoneId FUSEAU = ZoneId.of("Indian/Antananarivo");
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int MOTIF_MAX = 255;
    private static final int COMMENTAIRE_MAX = 500;

    /**
     * Rôles de validation transmis par un intérim, et ce qu'ils permettent. Jamais ADMIN, MAKER, IT, FINANCE
     * ni AUDIT. Ils valent pour les demandes d'achat, les bons de commande, les missions et les inventaires,
     * pas pour le barème des per diem, les comptes ni la transmission à la Finance.
     */
    private static final Map<String, String> ROLES_TRANSMIS = new LinkedHashMap<>();
    static {
        ROLES_TRANSMIS.put(Habilitations.MG, "Moyens Généraux");
        ROLES_TRANSMIS.put(Habilitations.roleChecker(Habilitations.MG), "Décision CODEP, bons de commande, inventaires");
        ROLES_TRANSMIS.put("CONTROLEUR", "Contrôleur de gestion");
        ROLES_TRANSMIS.put("DFC", "D.F.C.");
        ROLES_TRANSMIS.put("SG", "S.G.");
        ROLES_TRANSMIS.put("DG", "D.G. (missions du S.G.)");
        ROLES_TRANSMIS.put(Habilitations.roleChecker(Habilitations.RH), "D.R.H. (missions)");
    }

    private final InterimRepo interimRepo;
    private final UtilisateurRepo utilisateurRepo;
    private final UtilisateurService utilisateurService;
    private final EmailSenderService emailSenderService;

    /** Durée maximale d'un intérim, en jours ; au-delà, en déclarer un nouveau. */
    @Value("${interim.duree-max-jours:90}")
    private int dureeMaxJours = 90;

    /** Date du jour à Madagascar : les bornes d'un intérim sont des jours locaux. */
    public static LocalDate aujourdhui() {
        return LocalDate.now(FUSEAU);
    }

    public int getDureeMaxJours() {
        return dureeMaxJours;
    }

    // ── Lecture ──────────────────────────────────────────────────────────────

    /** Titulaires que cette personne remplace aujourd'hui. Pas de chaîne : seuls ses propres intérims comptent. */
    public List<Utilisateur> titulairesRemplacesPar(Utilisateur interimaire) {
        return interimRepo.findEnVigueurParInterimaire(interimaire.getId(), aujourdhui(), Statut.VALIDE).stream()
                .map(Interim::getTitulaire).toList();
    }

    /** Intérims que cette personne assure aujourd'hui (bandeau). */
    public List<Interim> assuresPar(Utilisateur interimaire) {
        return interimRepo.findEnVigueurParInterimaire(interimaire.getId(), aujourdhui(), Statut.VALIDE);
    }

    /**
     * Demandeurs dont cette personne valide l'étape N+1 à la place d'un collaborateur absent : la demande
     * de l'intérimaire attend le titulaire qu'il remplace, et il ne peut pas la valider lui-même. Elle
     * revient à ses validateurs assignés ou, à défaut, au supérieur du titulaire.
     */
    public List<Integer> demandeursASuppleer(Utilisateur superieur) {
        return interimRepo.findTenusParUnCollaborateur(superieur.getId(), aujourdhui(), Statut.VALIDE).stream()
                .filter(i -> sansValidateurDisponible(i.getInterimaire(), i.getTitulaire()))
                .map(i -> i.getInterimaire().getId()).toList();
    }

    private static boolean sansValidateurDisponible(Utilisateur demandeur, Utilisateur absent) {
        return demandeur.getValidateurs() == null || demandeur.getValidateurs().stream()
                .noneMatch(v -> v.isActif() && !Habilitations.estAuteur(v, demandeur, absent));
    }

    /**
     * Destinataire d'un mail « à valider ».
     *
     * @param titulaire personne qu'il remplace ; {@code null} s'il est prévenu en son nom
     */
    public record Destinataire(Utilisateur personne, Utilisateur titulaire) {}

    /**
     * Ajoute aux valideurs les personnes qui les remplacent aujourd'hui, une seule fois par adresse.
     * Quatre yeux : un auteur du dossier (demandeur, créateur…) n'est pas prévenu comme intérimaire, ni la
     * personne qui le remplace. Le titulaire garde ses mails.
     */
    public List<Destinataire> avecInterimaires(Collection<Utilisateur> valideurs, Utilisateur... auteurs) {
        Map<String, Destinataire> parAdresse = new LinkedHashMap<>();
        for (Utilisateur v : destinataires(valideurs.toArray(Utilisateur[]::new))) {
            parAdresse.put(adresse(v), new Destinataire(v, null));
        }
        for (Utilisateur v : valideurs) {
            if (v == null || Habilitations.estAuteur(v, auteurs)) continue;
            interimaireDe(v)
                    .filter(i -> !Habilitations.estAuteur(i, auteurs))
                    .filter(i -> i.getMail() != null && !i.getMail().isBlank())
                    .ifPresent(i -> parAdresse.putIfAbsent(adresse(i), new Destinataire(i, v)));
        }
        return List.copyOf(parAdresse.values());
    }

    /** Destinataires de l'étape N+1 : supérieur, validateurs assignés, leurs intérimaires et l'éventuel suppléant. */
    public List<Destinataire> valideursN1(Utilisateur demandeur) {
        List<Utilisateur> valideurs = new ArrayList<>();
        Utilisateur superieur = demandeur.getSuperieurHierarchique();
        if (superieur != null) valideurs.add(superieur);
        if (demandeur.getValidateurs() != null) valideurs.addAll(demandeur.getValidateurs());
        List<Destinataire> destinataires = new ArrayList<>(avecInterimaires(valideurs, demandeur));
        // Le demandeur remplace son propre N+1 : le supérieur de celui-ci prend le relais, en son nom.
        // Pas de chaîne : la personne qui remplace ce supérieur n'a pas ce droit, elle n'est pas prévenue.
        Utilisateur relais = superieur == null ? null : superieur.getSuperieurHierarchique();
        if (relais != null && relais.getMail() != null && !relais.getMail().isBlank()
                && demandeursASuppleer(relais).contains(demandeur.getId())
                && destinataires.stream().noneMatch(d -> adresse(d.personne()).equals(adresse(relais)))) {
            destinataires.add(new Destinataire(relais, null));
        }
        return destinataires;
    }

    /** Personne qui remplace ce titulaire aujourd'hui. */
    public Optional<Utilisateur> interimaireDe(Utilisateur titulaire) {
        return interimRepo.findEnVigueurParTitulaire(titulaire.getId(), aujourdhui(), Statut.VALIDE)
                .map(Interim::getInterimaire);
    }

    /** Intérims où la personne est titulaire ou intérimaire. */
    public List<Interim> concernant(Utilisateur u) {
        return interimRepo.findConcernant(u.getId());
    }

    public List<Interim> enAttente() {
        return interimRepo.findByStatutOrderByDateDebutAscIdAsc(Statut.EN_ATTENTE);
    }

    /** Intérims en attente que cette personne peut décider. */
    public List<Interim> aDeciderPar(Utilisateur u, Authentication auth) {
        if (!Habilitations.peutValider(auth, Habilitations.IT)) return List.of();
        return enAttente().stream().filter(i -> peutDecider(i, u, auth)).toList();
    }

    /**
     * Liste de tous les intérims, filtrée.
     *
     * @param etat  état affiché ({@code null} : tous)
     * @param texte texte cherché dans le nom ou le prénom du titulaire et de l'intérimaire
     */
    public Page<Interim> rechercher(Etat etat, String texte, Pageable pageable) {
        LocalDate jour = aujourdhui();
        String recherche = texte == null ? "" : texte.trim().toLowerCase();
        Specification<Interim> spec = (i, requete, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (etat != null) {
                p.add(cb.equal(i.get("statut"), switch (etat) {
                    case EN_ATTENTE -> Statut.EN_ATTENTE;
                    case REFUSE -> Statut.REFUSE;
                    case REVOQUE -> Statut.REVOQUE;
                    case A_VENIR, EN_COURS, TERMINE -> Statut.VALIDE;
                }));
                switch (etat) {
                    case A_VENIR -> p.add(cb.greaterThan(i.<LocalDate>get("dateDebut"), jour));
                    case TERMINE -> p.add(cb.lessThan(i.<LocalDate>get("dateFin"), jour));
                    case EN_COURS -> {
                        p.add(cb.lessThanOrEqualTo(i.<LocalDate>get("dateDebut"), jour));
                        p.add(cb.greaterThanOrEqualTo(i.<LocalDate>get("dateFin"), jour));
                    }
                    default -> { }
                }
            }
            for (String mot : recherche.isEmpty() ? new String[0] : recherche.split("\\s+")) {
                String motif = "%" + mot.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                List<Predicate> noms = new ArrayList<>();
                for (String personne : List.of("titulaire", "interimaire")) {
                    for (String champ : List.of("nom", "prenom")) {
                        noms.add(cb.like(cb.lower(i.get(personne).get(champ)), motif, '\\'));
                    }
                }
                p.add(cb.or(noms.toArray(Predicate[]::new)));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        return interimRepo.findAll(spec, pageable);
    }

    /** Droits de validation que l'intérim transmet : montrés à celui qui le valide. */
    public List<String> droitsTransmis(Utilisateur titulaire) {
        List<String> droits = new ArrayList<>();
        ROLES_TRANSMIS.forEach((role, libelle) -> {
            if (Habilitations.compteARole(titulaire, role)) droits.add(libelle);
        });
        long n1 = utilisateurRepo.findBySuperieurHierarchique_Id(titulaire.getId()).stream()
                .filter(Utilisateur::isActif).count();
        if (n1 > 0) droits.add("N+1 de " + n1 + " collaborateur(s)");
        long assignes = utilisateurRepo.findUtilisateursAValiderByValidateurId(titulaire.getId()).stream()
                .filter(Utilisateur::isActif).count();
        if (assignes > 0) droits.add("Validateur assigné de " + assignes + " personne(s)");
        return droits;
    }

    // ── Droits ───────────────────────────────────────────────────────────────

    /** Déclarer l'intérim d'une autre personne (absence imprévue). */
    public static boolean peutDeclarerPourAutrui(Authentication auth) {
        return Habilitations.peutCreer(auth, Habilitations.IT);
    }

    /** Valider ou refuser : valideur IT, qui n'est ni le déclarant, ni le titulaire, ni l'intérimaire. */
    public boolean peutDecider(Interim i, Utilisateur u, Authentication auth) {
        return i.estEnAttente() && Habilitations.peutValiderDemandeDe(auth, Habilitations.IT, u,
                i.getSaisiPar(), i.getTitulaire(), i.getInterimaire());
    }

    /** Mettre fin à un intérim, ou le retirer avant décision (dans ce cas, aussi par le déclarant). */
    public boolean peutRevoquer(Interim i, Utilisateur u, Authentication auth) {
        boolean ouvert = i.estEnAttente()
                || i.getStatut() == Statut.VALIDE && !i.getDateFin().isBefore(aujourdhui());
        return ouvert && (Habilitations.estLaMemePersonne(u, i.getTitulaire())
                || i.estEnAttente() && Habilitations.estAuteur(u, i.getSaisiPar())
                || Habilitations.peutValider(auth, Habilitations.IT));
    }

    // ── Déclaration ──────────────────────────────────────────────────────────

    /**
     * Déclare un intérim, en attente de validation.
     *
     * @param titulaireId personne remplacée ; {@code null} = l'auteur lui-même
     * @throws IllegalArgumentException saisie refusée, avec la raison
     */
    @Transactional
    public Interim declarer(Integer titulaireId, Integer interimaireId, LocalDate debut, LocalDate fin,
                            String motif, Utilisateur auteur, Authentication auth) {
        Utilisateur titulaire = titulaireId == null || titulaireId == auteur.getId()
                ? auteur : personne(titulaireId, "Titulaire");
        if (!Habilitations.estLaMemePersonne(titulaire, auteur) && !peutDeclarerPourAutrui(auth)) {
            throw new AccessDeniedException("Vous ne pouvez déclarer que votre propre intérim.");
        }
        if (interimaireId == null) throw new IllegalArgumentException("Choisissez l'intérimaire.");
        Utilisateur interimaire = personne(interimaireId, "Intérimaire");
        verifierPersonnes(titulaire, interimaire);
        verifierPeriode(debut, fin);
        String motifNet = texteObligatoire(motif, "Le motif est obligatoire.", MOTIF_MAX);
        refuserChevauchement(titulaire, debut, fin, EnumSet.of(Statut.EN_ATTENTE, Statut.VALIDE));

        Interim i = new Interim();
        i.setTitulaire(titulaire);
        i.setInterimaire(interimaire);
        i.setDateDebut(debut);
        i.setDateFin(fin);
        i.setMotif(motifNet);
        i.setSaisiPar(auteur);
        i.setDateSaisie(LocalDateTime.now());
        i = interimRepo.save(i);
        notifierValideurs(i);
        return i;
    }

    private Utilisateur personne(int id, String role) {
        return utilisateurRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(role + " introuvable."));
    }

    private void verifierPersonnes(Utilisateur titulaire, Utilisateur interimaire) {
        if (Habilitations.estLaMemePersonne(titulaire, interimaire)) {
            throw new IllegalArgumentException("Le titulaire et l'intérimaire doivent être deux personnes différentes.");
        }
        if (!titulaire.isActif() || !interimaire.isActif()) {
            throw new IllegalArgumentException("Le titulaire et l'intérimaire doivent avoir un compte actif.");
        }
        if (interimaire.getRoles().isEmpty()) {
            throw new IllegalArgumentException(nom(interimaire) + " n'a pas accès à l'application : "
                    + "demandez d'abord l'attribution du rôle USER.");
        }
        if (Habilitations.compteARole(interimaire, Habilitations.AUDIT)) {
            throw new IllegalArgumentException("Une personne de l'audit ne peut pas être intérimaire.");
        }
        if (droitsTransmis(titulaire).isEmpty()) {
            throw new IllegalArgumentException(nom(titulaire) + " n'a aucun droit de validation à transmettre.");
        }
    }

    private void verifierPeriode(LocalDate debut, LocalDate fin) {
        if (debut == null || fin == null) {
            throw new IllegalArgumentException("Les dates de début et de fin sont obligatoires.");
        }
        if (fin.isBefore(debut)) {
            throw new IllegalArgumentException("La date de fin précède la date de début.");
        }
        if (debut.isBefore(aujourdhui())) {
            throw new IllegalArgumentException("Un intérim ne peut pas commencer dans le passé.");
        }
        if (ChronoUnit.DAYS.between(debut, fin) + 1 > dureeMaxJours) {
            throw new IllegalArgumentException("Un intérim dure au plus " + dureeMaxJours
                    + " jours : déclarez-en un nouveau pour la suite.");
        }
    }

    private void refuserChevauchement(Utilisateur titulaire, LocalDate debut, LocalDate fin, Set<Statut> statuts) {
        interimRepo.findChevauchements(titulaire.getId(), statuts, debut, fin).stream().findFirst().ifPresent(x -> {
            throw new IllegalArgumentException(nom(titulaire) + " a déjà un intérim "
                    + (x.estEnAttente() ? "en attente" : "validé") + " du " + JOUR.format(x.getDateDebut())
                    + " au " + JOUR.format(x.getDateFin()) + " (" + nom(x.getInterimaire()) + ").");
        });
    }

    // ── Décision ─────────────────────────────────────────────────────────────

    @Transactional
    public Interim valider(int id, Utilisateur valideur, Authentication auth) {
        Interim i = aDecider(id, valideur, auth);
        // La situation a pu changer depuis la déclaration
        if (i.getDateFin().isBefore(aujourdhui())) {
            throw new IllegalArgumentException("La période de cet intérim est terminée : refusez-le.");
        }
        verifierPersonnes(i.getTitulaire(), i.getInterimaire());
        refuserChevauchement(i.getTitulaire(), i.getDateDebut(), i.getDateFin(), EnumSet.of(Statut.VALIDE));
        return decider(i, Statut.VALIDE, valideur, null);
    }

    @Transactional
    public Interim refuser(int id, Utilisateur valideur, Authentication auth, String motif) {
        Interim i = aDecider(id, valideur, auth);
        return decider(i, Statut.REFUSE, valideur,
                texteObligatoire(motif, "Le motif du refus est obligatoire.", COMMENTAIRE_MAX));
    }

    private Interim aDecider(int id, Utilisateur valideur, Authentication auth) {
        Interim i = verrouiller(id);
        if (!i.estEnAttente()) {
            throw new IllegalArgumentException("Cet intérim a déjà été traité.");
        }
        if (!peutDecider(i, valideur, auth)) {
            throw new AccessDeniedException(Habilitations.peutValider(auth, Habilitations.IT)
                    ? "Vous êtes concerné par cet intérim : une autre personne doit le décider."
                    : "Vous ne pouvez pas décider de cet intérim.");
        }
        return i;
    }

    private Interim decider(Interim i, Statut statut, Utilisateur valideur, String commentaire) {
        i.setStatut(statut);
        i.setDecidePar(valideur);
        i.setDateDecision(LocalDateTime.now());
        i.setCommentaireDecision(commentaire);
        try {
            i = interimRepo.saveAndFlush(i);
        } catch (DataIntegrityViolationException e) {
            // Deux intérims du même titulaire validés en même temps : la base n'en garde qu'un
            throw new IllegalArgumentException("Un autre intérim vient d'être validé pour ce titulaire sur la même période.", e);
        }
        String periode = periode(i);
        if (statut == Statut.VALIDE) {
            notifierSuite(i, "ok", "Validé", "Un intérim a été validé : " + nom(i.getInterimaire()) + " remplace "
                    + nom(i.getTitulaire()) + " pour les validations, " + periode + ".", valideur, null,
                    i.getTitulaire(), i.getInterimaire(), i.getSaisiPar());
        } else {
            notifierSuite(i, "ko", "Refusé", "L'intérim de " + nom(i.getTitulaire()) + " " + periode
                    + " a été refusé : aucun droit n'est transmis.", valideur, commentaire,
                    i.getTitulaire(), i.getSaisiPar());
        }
        return i;
    }

    // ── Révocation ───────────────────────────────────────────────────────────

    /** Met fin à l'intérim, avec effet immédiat ; retire la déclaration si elle attend encore. */
    @Transactional
    public Interim revoquer(int id, Utilisateur auteur, Authentication auth, String motif) {
        Interim i = verrouiller(id);
        if (!i.estEnAttente() && i.getStatut() != Statut.VALIDE) {
            throw new IllegalArgumentException("Cet intérim a déjà pris fin.");
        }
        if (!peutRevoquer(i, auteur, auth)) {
            throw new AccessDeniedException(i.getDateFin().isBefore(aujourdhui()) && !i.estEnAttente()
                    ? "Cet intérim est déjà terminé." : "Vous ne pouvez pas mettre fin à cet intérim.");
        }
        boolean etaitValide = i.getStatut() == Statut.VALIDE;
        i.setMotifRevocation(texteObligatoire(motif, "Le motif est obligatoire.", COMMENTAIRE_MAX));
        i.setStatut(Statut.REVOQUE);
        i.setRevoquePar(auteur);
        i.setDateRevocation(LocalDateTime.now());
        i = interimRepo.save(i);
        if (etaitValide) {
            notifierSuite(i, "ko", "Révoqué", "L'intérim de " + nom(i.getTitulaire()) + " par "
                    + nom(i.getInterimaire()) + ", prévu " + periode(i) + ", a pris fin.", auteur, i.getMotifRevocation(),
                    i.getTitulaire(), i.getInterimaire(), i.getSaisiPar());
        }
        return i;
    }

    // ── Notifications (envoyées après le commit) ─────────────────────────────

    /** Prévient les valideurs IT qui peuvent décider ; à défaut, les administrateurs. */
    private void notifierValideurs(Interim i) {
        Collection<Utilisateur> destinataires = valideurs(i, Habilitations.roleChecker(Habilitations.IT));
        if (destinataires.isEmpty()) destinataires = valideurs(i, Habilitations.ADMIN);
        if (destinataires.isEmpty()) {
            log.warn("Intérim {} : aucun valideur à prévenir.", i.getId());
            return;
        }
        List<String> droits = droitsTransmis(i.getTitulaire());
        List<Mail> mails = new ArrayList<>();
        for (Utilisateur d : destinataires) {
            Map<String, Object> props = proprietes(i, d);
            props.put("declarant", i.getSaisiPar());
            props.put("droits", String.join(", ", droits));
            props.put("motif", i.getMotif());
            props.put("lien", emailSenderService.lien("/interim/gestion"));
            mails.add(new Mail("interimSoumis", d.getMail(),
                    "[AFG Bank - Achat] - Intérim à valider : " + nom(i.getTitulaire()), props));
        }
        apresCommit(() -> mails.forEach(emailSenderService::sendEmail));
    }

    private Collection<Utilisateur> valideurs(Interim i, String role) {
        return destinataires(utilisateurService.getUtilisateursByRole(role).stream()
                .filter(u -> !Habilitations.estAuteur(u, i.getSaisiPar(), i.getTitulaire(), i.getInterimaire()))
                .toArray(Utilisateur[]::new));
    }

    /** Prévient les personnes concernées, sauf l'auteur de l'action. */
    private void notifierSuite(Interim i, String ton, String statut, String message, Utilisateur auteur,
                               String motif, Utilisateur... concernes) {
        List<Mail> mails = new ArrayList<>();
        for (Utilisateur d : destinataires(concernes)) {
            if (Habilitations.estLaMemePersonne(d, auteur)) continue;
            Map<String, Object> props = proprietes(i, d);
            props.put("ton", ton);
            props.put("statut", statut);
            props.put("message", message);
            props.put("auteur", auteur);
            props.put("motif", motif);
            props.put("lien", emailSenderService.lien("/interim"));
            mails.add(new Mail("interimSuite", d.getMail(),
                    "[AFG Bank - Achat] - Intérim de " + nom(i.getTitulaire()) + " : " + statut.toLowerCase(), props));
        }
        apresCommit(() -> mails.forEach(emailSenderService::sendEmail));
    }

    /** Personnes joignables, sans doublon d'adresse. */
    private static Collection<Utilisateur> destinataires(Utilisateur... personnes) {
        Map<String, Utilisateur> parAdresse = new LinkedHashMap<>();
        for (Utilisateur u : personnes) {
            if (u == null || u.getMail() == null || u.getMail().isBlank()) continue;
            parAdresse.putIfAbsent(adresse(u), u);
        }
        return parAdresse.values();
    }

    private static String adresse(Utilisateur u) {
        return u.getMail().trim().toLowerCase();
    }

    private static Map<String, Object> proprietes(Interim i, Utilisateur destinataire) {
        Map<String, Object> props = new HashMap<>();
        props.put("destinataire", destinataire);
        props.put("titulaire", i.getTitulaire());
        props.put("interimaire", i.getInterimaire());
        props.put("periode", periode(i));
        return props;
    }

    private static void apresCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    action.run();
                } catch (Exception e) {
                    log.error("Échec de l'envoi des notifications d'intérim", e);
                }
            }
        });
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Interim verrouiller(int id) {
        return interimRepo.verrouiller(id)
                .orElseThrow(() -> new IllegalArgumentException("Intérim introuvable."));
    }

    private static String texteObligatoire(String texte, String messageSiVide, int max) {
        String net = texte == null ? "" : texte.trim();
        if (net.isEmpty()) throw new IllegalArgumentException(messageSiVide);
        if (net.length() > max) throw new IllegalArgumentException("Le motif compte au plus " + max + " caractères.");
        return net;
    }

    private static String periode(Interim i) {
        return "du " + JOUR.format(i.getDateDebut()) + " au " + JOUR.format(i.getDateFin());
    }

    private static String nom(Utilisateur u) {
        return u.getPrenom() == null || u.getPrenom().isBlank() ? u.getNom() : u.getPrenom() + " " + u.getNom();
    }
}
