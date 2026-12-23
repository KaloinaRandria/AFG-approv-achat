package afg.achat.afgApprovAchat.service.interim;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.interim.Interim;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.interim.InterimRepo;
import afg.achat.afgApprovAchat.service.bonCommande.BonCommandeManuelService;
import afg.achat.afgApprovAchat.service.perdiem.MissionWorkflowService;
import afg.achat.afgApprovAchat.service.stock.InventaireService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Mail du premier jour d'un intérim : les demandes <b>déjà en attente</b> du titulaire, dont les mails
 * « à valider » sont partis avant l'intérim.
 *
 * <p>Chaque intérim n'est rappelé qu'une fois, sans rien enregistrer : le matin de son premier jour s'il a
 * été validé avant, à sa validation s'il avait déjà commencé.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InterimRappelService {

    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    /** Demandes citées dans le mail ; au-delà, seul leur nombre est donné. */
    private static final int LIGNES_MAX = 20;

    private final InterimRepo interimRepo;
    private final DemandesInterimService demandesInterimService;
    private final BonCommandeManuelService bonCommandeManuelService;
    private final MissionWorkflowService missionWorkflowService;
    private final InventaireService inventaireService;
    private final EmailSenderService emailSenderService;

    /** Tous les jours à 7 h par défaut ; {@code interim.rappel.cron=-} pour désactiver. */
    @Scheduled(cron = "${interim.rappel.cron:0 0 7 * * *}", zone = "Indian/Antananarivo")
    public void rappelerChaqueMatin() {
        LocalDate jour = InterimService.aujourdhui();
        for (Interim i : interimRepo.findEnVigueur(jour, Interim.Statut.VALIDE)) {
            if (!jour.equals(jourDuRappel(i))) continue;
            try {
                envoyer(i);
            } catch (Exception e) {
                log.error("Rappel de l'intérim {} non envoyé", i.getId(), e);
            }
        }
    }

    /**
     * Le premier jour de l'intérim s'il a été validé avant. Sinon, il a déjà été rappelé à sa validation
     * ({@code null}), sauf s'il vient d'un congé : afg-rh l'a validé sans passer par ici, il est rappelé le
     * lendemain matin.
     */
    static LocalDate jourDuRappel(Interim i) {
        LocalDate decision = i.getDateDecision() == null ? null : i.getDateDecision().toLocalDate();
        if (decision == null || decision.isBefore(i.getDateDebut())) return i.getDateDebut();
        return i.getSource() == Interim.Source.RH ? decision.plusDays(1) : null;
    }

    /** À appeler après la validation d'un intérim : prévient tout de suite si la période a commencé. */
    public void apresValidation(int interimId) {
        interimRepo.findById(interimId)
                .filter(i -> i.etatLe(InterimService.aujourdhui()) == Interim.Etat.EN_COURS)
                .ifPresent(this::envoyer);
    }

    private void envoyer(Interim i) {
        if (!i.getTitulaire().isActif() || !i.getInterimaire().isActif()) return;
        String mail = i.getInterimaire().getMail();
        if (mail == null || mail.isBlank()) return;
        Page<DemandeMere> demandes = demandesInterimService.enAttenteDe(i.getTitulaire(), i.getInterimaire(), LIGNES_MAX);
        List<String> autres = autresDossiers(i.getTitulaire(), i.getInterimaire());
        if (demandes.isEmpty() && autres.isEmpty()) return;
        long total = demandes.getTotalElements();

        List<Map<String, String>> lignes = demandes.stream().map(d -> Map.of(
                "id", d.getId(),
                "demandeur", d.getDemandeur().getPrenom() + " " + d.getDemandeur().getNom(),
                "etape", StatutDemande.getLibelle(d.getStatut()))).toList();
        Map<String, Object> props = new HashMap<>();
        props.put("destinataire", i.getInterimaire());
        props.put("titulaire", i.getTitulaire());
        props.put("dateFin", JOUR.format(i.getDateFin()));
        props.put("nombre", total);
        props.put("autres", autres);
        props.put("demandes", lignes);
        props.put("lien", emailSenderService.lien(autres.isEmpty() ? "/demande/list?scope=INTERIM" : "/dashboard"));
        emailSenderService.sendEmail(new Mail("interimDebut", mail,
                "[AFG Bank - Achat] - Intérim : "
                + (autres.isEmpty() ? total + " demande(s) à valider" : "dossiers à valider"), props));
    }

    /** Bons de commande, missions et inventaires en attente : leur nombre seulement (sans connexion, donc sans droit propre). */
    private List<String> autresDossiers(Utilisateur titulaire, Utilisateur interimaire) {
        List<String> lignes = new ArrayList<>();
        int bons = bonCommandeManuelService.aDeciderParInterim(interimaire, null, titulaire).size();
        int missions = missionWorkflowService.aDeciderParInterim(interimaire, null, titulaire).size();
        int inventaires = inventaireService.aDeciderParInterim(interimaire, null, titulaire).size();
        if (bons > 0) lignes.add(bons + " bon(s) de commande à valider");
        if (missions > 0) lignes.add(missions + " mission(s) ou décompte(s) de retour à valider");
        if (inventaires > 0) lignes.add(inventaires + " inventaire(s) à valider");
        return lignes;
    }
}
