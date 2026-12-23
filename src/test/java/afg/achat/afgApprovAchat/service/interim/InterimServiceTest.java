package afg.achat.afgApprovAchat.service.interim;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.email.Mail;
import afg.achat.afgApprovAchat.model.interim.Interim;
import afg.achat.afgApprovAchat.model.interim.Interim.Etat;
import afg.achat.afgApprovAchat.model.interim.Interim.Statut;
import afg.achat.afgApprovAchat.model.utilisateur.Role;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.interim.InterimRepo;
import afg.achat.afgApprovAchat.repository.utilisateur.UtilisateurRepo;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterimServiceTest {

    @Mock InterimRepo interimRepo;
    @Mock UtilisateurRepo utilisateurRepo;
    @Mock UtilisateurService utilisateurService;
    @Mock EmailSenderService mails;
    @InjectMocks InterimService service;

    private final LocalDate jour = InterimService.aujourdhui();
    private final Utilisateur titulaire = personne(1, "USER", "DFC");
    private final Utilisateur remplacant = personne(2, "USER");
    private final Utilisateur maker = personne(3, "IT", "MAKER");
    private final Utilisateur checker = personne(4, "IT", "CHECKER");

    private Utilisateur personne(int id, String... roles) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom("P" + id);
        u.setMail("p" + id + "@exemple.mg");
        u.setRoles(Arrays.stream(roles).map(r -> {
            Role role = new Role();
            role.setRole(r);
            return role;
        }).collect(Collectors.toSet()));
        return u;
    }

    private static Authentication auth(Utilisateur u) {
        return new UsernamePasswordAuthenticationToken(u, null, AuthorityUtils.createAuthorityList(
                u.getRoles().stream().map(r -> "ROLE_" + r.getRole()).toArray(String[]::new)));
    }

    private void connaitre(Utilisateur... personnes) {
        for (Utilisateur u : personnes) when(utilisateurRepo.findById(u.getId())).thenReturn(Optional.of(u));
    }

    @BeforeEach
    void preparer() {
        connaitre(titulaire, remplacant, maker, checker);
        when(interimRepo.save(any())).thenAnswer(a -> a.getArgument(0));
        when(interimRepo.saveAndFlush(any())).thenAnswer(a -> a.getArgument(0));
        when(utilisateurService.getUtilisateursByRole("IT+CHECKER")).thenReturn(List.of(checker));
    }

    private Interim declarer(Utilisateur auteur, Integer titulaireId, int interimaireId, LocalDate debut, LocalDate fin) {
        return service.declarer(titulaireId, interimaireId, debut, fin, " Congé ", auteur, auth(auteur));
    }

    private Interim enBase(Statut statut, Utilisateur saisiPar, LocalDate debut, LocalDate fin) {
        Interim i = new Interim();
        i.setId(10);
        i.setTitulaire(titulaire);
        i.setInterimaire(remplacant);
        i.setSaisiPar(saisiPar);
        i.setDateDebut(debut);
        i.setDateFin(fin);
        i.setMotif("Congé");
        i.setStatut(statut);
        when(interimRepo.verrouiller(10)).thenReturn(Optional.of(i));
        return i;
    }

    private List<Mail> mailsEnvoyes() {
        ArgumentCaptor<Mail> m = ArgumentCaptor.forClass(Mail.class);
        verify(mails, atLeast(0)).sendEmail(m.capture());
        return m.getAllValues();
    }

    private void refuse(String extrait, org.junit.jupiter.api.function.Executable action) {
        RuntimeException e = assertThrows(RuntimeException.class, action);
        assertTrue(e.getMessage().contains(extrait), e.getMessage());
        verify(interimRepo, never()).save(any());
        verify(interimRepo, never()).saveAndFlush(any());
    }

    // ── Déclaration ──

    @Test
    void leTitulaireDeclareLeSien() {
        Interim i = declarer(titulaire, null, 2, jour, jour.plusDays(4));
        assertSame(titulaire, i.getTitulaire());
        assertSame(titulaire, i.getSaisiPar());
        assertEquals(Statut.EN_ATTENTE, i.getStatut());
        assertEquals("Congé", i.getMotif());
        assertEquals(List.of("p4@exemple.mg"), mailsEnvoyes().stream().map(Mail::getMailTo).toList());
    }

    @Test
    void seulUnMakerItDeclarePourUnAutre() {
        assertSame(maker, declarer(maker, 1, 2, jour, jour).getSaisiPar());
        clearInvocations(interimRepo);
        assertThrows(AccessDeniedException.class, () -> declarer(remplacant, 1, 2, jour, jour));
        verify(interimRepo, never()).save(any());
    }

    @Test
    void periodeRefusee() {
        refuse("précède", () -> declarer(titulaire, null, 2, jour.plusDays(2), jour.plusDays(1)));
        refuse("passé", () -> declarer(titulaire, null, 2, jour.minusDays(1), jour.plusDays(1)));
        refuse("90 jours", () -> declarer(titulaire, null, 2, jour, jour.plusDays(90)));
        refuse("obligatoires", () -> declarer(titulaire, null, 2, jour, null));
        // 90 jours, bornes comprises
        clearInvocations(interimRepo);
        assertNotNull(declarer(titulaire, null, 2, jour, jour.plusDays(89)));
    }

    @Test
    void personnesRefusees() {
        refuse("différentes", () -> declarer(titulaire, null, 1, jour, jour));
        connaitre(personne(5, "AUDIT"), personne(6));
        refuse("audit", () -> declarer(titulaire, null, 5, jour, jour));
        refuse("pas accès", () -> declarer(titulaire, null, 6, jour, jour));
        remplacant.setActif(false);
        refuse("actif", () -> declarer(titulaire, null, 2, jour, jour));
        // Sans rôle de validation ni collaborateur : rien à transmettre
        refuse("aucun droit", () -> declarer(personne(7, "USER", "MAKER", "FINANCE"), null, 3, jour, jour));
    }

    @Test
    void chevauchementRefuse() {
        Interim existant = enBase(Statut.VALIDE, titulaire, jour, jour.plusDays(3));
        when(interimRepo.findChevauchements(eq(1), any(), any(), any())).thenReturn(List.of(existant));
        refuse("déjà un intérim validé", () -> declarer(titulaire, null, 2, jour.plusDays(3), jour.plusDays(5)));
    }

    @Test
    void droitsTransmisSeulementDeValidation() {
        assertEquals(List.of("D.F.C."), service.droitsTransmis(titulaire));
        // Le rôle composé doit être porté en entier
        assertEquals(List.of("Moyens Généraux"), service.droitsTransmis(personne(8, "MOYENS_GENERAUX", "MAKER", "ADMIN")));
        assertEquals(2, service.droitsTransmis(personne(8, "MOYENS_GENERAUX", "CHECKER")).size());
        Utilisateur parti = personne(9);
        parti.setActif(false);
        when(utilisateurRepo.findBySuperieurHierarchique_Id(8)).thenReturn(List.of(remplacant, parti));
        assertEquals(List.of("N+1 de 1 collaborateur(s)"), service.droitsTransmis(personne(8, "USER")));
    }

    // ── Décision ──

    @Test
    void validationParUnePersonneNonConcernee() {
        enBase(Statut.EN_ATTENTE, maker, jour, jour);
        Interim i = service.valider(10, checker, auth(checker));
        assertEquals(Statut.VALIDE, i.getStatut());
        assertSame(checker, i.getDecidePar());
        assertEquals(Set.of("p1@exemple.mg", "p2@exemple.mg", "p3@exemple.mg"),
                mailsEnvoyes().stream().map(Mail::getMailTo).collect(Collectors.toSet()));
    }

    @Test
    void quatreYeux() {
        Interim i = enBase(Statut.EN_ATTENTE, checker, jour, jour);
        refuse("autre personne", () -> service.valider(10, checker, auth(checker)));   // déclarant
        i.setSaisiPar(maker);
        i.setTitulaire(checker);
        refuse("autre personne", () -> service.valider(10, checker, auth(checker)));   // titulaire
        i.setTitulaire(titulaire);
        i.setInterimaire(checker);
        refuse("autre personne", () -> service.refuser(10, checker, auth(checker), "x")); // intérimaire
        i.setInterimaire(remplacant);
        refuse("ne pouvez pas", () -> service.valider(10, maker, auth(maker)));        // sans le rôle
    }

    @Test
    void laSituationEstReverifieeALaValidation() {
        enBase(Statut.EN_ATTENTE, titulaire, jour.minusDays(3), jour.minusDays(1));
        refuse("terminée", () -> service.valider(10, checker, auth(checker)));
        enBase(Statut.EN_ATTENTE, titulaire, jour, jour);
        remplacant.setActif(false);
        refuse("actif", () -> service.valider(10, checker, auth(checker)));
        enBase(Statut.VALIDE, titulaire, jour, jour);
        refuse("déjà été traité", () -> service.refuser(10, checker, auth(checker), "x"));
    }

    @Test
    void deuxValidationsSimultanees() {
        enBase(Statut.EN_ATTENTE, titulaire, jour, jour);
        when(interimRepo.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("ex_interim_titulaire"));
        var e = assertThrows(IllegalArgumentException.class, () -> service.valider(10, checker, auth(checker)));
        assertTrue(e.getMessage().contains("même période"));
        assertTrue(mailsEnvoyes().isEmpty());
    }

    @Test
    void refusMotive() {
        enBase(Statut.EN_ATTENTE, titulaire, jour, jour);
        refuse("obligatoire", () -> service.refuser(10, checker, auth(checker), " "));
        assertEquals("Non prévu", service.refuser(10, checker, auth(checker), "Non prévu").getCommentaireDecision());
        // Le remplaçant pressenti n'est pas prévenu d'un refus
        assertEquals(List.of("p1@exemple.mg"), mailsEnvoyes().stream().map(Mail::getMailTo).toList());
    }

    // ── Révocation ──

    @Test
    void revocation() {
        enBase(Statut.VALIDE, maker, jour.minusDays(2), jour);
        refuse("ne pouvez pas", () -> service.revoquer(10, remplacant, auth(remplacant), "x"));
        refuse("ne pouvez pas", () -> service.revoquer(10, maker, auth(maker), "x")); // déclarant : avant décision seulement
        Interim i = service.revoquer(10, titulaire, auth(titulaire), "Retour anticipé");
        assertEquals(Statut.REVOQUE, i.getStatut());
        assertSame(titulaire, i.getRevoquePar());
        assertEquals(Etat.REVOQUE, i.etatLe(jour));
        assertEquals(Set.of("p2@exemple.mg", "p3@exemple.mg"),
                mailsEnvoyes().stream().map(Mail::getMailTo).collect(Collectors.toSet()));
    }

    @Test
    void unInterimTermineNeSeRevoquePas() {
        enBase(Statut.VALIDE, titulaire, jour.minusDays(3), jour.minusDays(1));
        refuse("terminé", () -> service.revoquer(10, titulaire, auth(titulaire), "x"));
    }

    @Test
    void leDeclarantRetireSaDeclaration() {
        enBase(Statut.EN_ATTENTE, maker, jour, jour);
        assertEquals(Statut.REVOQUE, service.revoquer(10, maker, auth(maker), "Erreur").getStatut());
        assertTrue(mailsEnvoyes().isEmpty());
    }

    // ── Période ──

    @Test
    void bornesComprises() {
        Interim i = enBase(Statut.VALIDE, titulaire, jour, jour.plusDays(2));
        assertEquals(Etat.A_VENIR, i.etatLe(jour.minusDays(1)));
        assertEquals(Etat.EN_COURS, i.etatLe(jour));
        assertEquals(Etat.EN_COURS, i.etatLe(jour.plusDays(2)));
        assertEquals(Etat.TERMINE, i.etatLe(jour.plusDays(3)));
        i.setStatut(Statut.EN_ATTENTE);
        assertEquals(Etat.EN_ATTENTE, i.etatLe(jour));
    }

    // ── Destinataires et suppléance (lot 2) ──────────────────────────────────

    private Interim enVigueur(Utilisateur absent, Utilisateur present) {
        Interim i = new Interim();
        i.setTitulaire(absent);
        i.setInterimaire(present);
        when(interimRepo.findEnVigueurParTitulaire(eq(absent.getId()), any(), eq(Statut.VALIDE))).thenReturn(Optional.of(i));
        return i;
    }

    @Test
    void lInterimaireEstPrevenuEnPlusDuTitulaireSaufPourSaPropreDemande() {
        enVigueur(titulaire, remplacant);
        assertEquals(List.of(new InterimService.Destinataire(titulaire, null),
                        new InterimService.Destinataire(remplacant, titulaire)),
                service.avecInterimaires(List.of(titulaire), maker));
        assertEquals(List.of(new InterimService.Destinataire(titulaire, null)),
                service.avecInterimaires(List.of(titulaire), remplacant));
        // Déjà prévenu en son nom : un seul mail
        assertEquals(2, service.avecInterimaires(List.of(titulaire, remplacant), maker).size());
    }

    @Test
    void laDemandeDeLInterimaireRemonteAuSuperieurDuTitulaireSaufValidateurAssigne() {
        Utilisateur chef = personne(5);
        titulaire.setSuperieurHierarchique(chef);
        remplacant.setSuperieurHierarchique(titulaire);
        Interim i = enVigueur(titulaire, remplacant);
        when(interimRepo.findTenusParUnCollaborateur(eq(5), any(), eq(Statut.VALIDE))).thenReturn(List.of(i));

        assertEquals(List.of(2), service.demandeursASuppleer(chef));
        assertEquals(List.of(titulaire, chef), service.valideursN1(remplacant).stream()
                .map(InterimService.Destinataire::personne).toList());

        remplacant.setValidateurs(new HashSet<>(Set.of(checker)));
        assertEquals(List.of(), service.demandeursASuppleer(chef));
    }
}
