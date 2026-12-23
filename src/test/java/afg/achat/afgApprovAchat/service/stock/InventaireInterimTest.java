package afg.achat.afgApprovAchat.service.stock;

import afg.achat.afgApprovAchat.email.EmailSenderService;
import afg.achat.afgApprovAchat.model.stock.inventaire.Inventaire;
import afg.achat.afgApprovAchat.model.stock.inventaire.Inventaire.Statut;
import afg.achat.afgApprovAchat.model.utilisateur.Role;
import afg.achat.afgApprovAchat.model.utilisateur.Utilisateur;
import afg.achat.afgApprovAchat.repository.ArticleRepo;
import afg.achat.afgApprovAchat.repository.stock.inventaire.InventaireRepo;
import afg.achat.afgApprovAchat.service.interim.InterimService;
import afg.achat.afgApprovAchat.service.utilisateur.UtilisateurService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Validation d'un inventaire par l'intérimaire d'un valideur des Moyens Généraux. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InventaireInterimTest {

    @Mock InventaireRepo inventaireRepo;
    @Mock ArticleRepo articleRepo;
    @Mock UtilisateurService utilisateurService;
    @Mock EmailSenderService emailSenderService;
    @Mock InterimService interimService;
    @InjectMocks InventaireService service;

    private final Authentication sansRole = new UsernamePasswordAuthenticationToken("u", null,
            AuthorityUtils.createAuthorityList("ROLE_USER"));
    private final Utilisateur auteur = personne(1);
    private final Utilisateur valideur = personne(2, "MOYENS_GENERAUX", "CHECKER");
    private final Utilisateur remplacant = personne(3);
    private final Inventaire inv = new Inventaire();

    private static Utilisateur personne(int id, String... roles) {
        Utilisateur u = new Utilisateur();
        u.setId(id);
        u.setNom("P" + id);
        u.setPrenom("X");
        u.setRoles(Arrays.stream(roles).map(r -> {
            Role role = new Role();
            role.setRole(r);
            return role;
        }).collect(Collectors.toSet()));
        return u;
    }

    @BeforeEach
    void preparer() {
        inv.setId(8);
        inv.setReference("INV-2026-0008");
        inv.setStatut(Statut.SOUMIS);
        inv.setCreePar(auteur);
        inv.setSoumisPar(auteur);
        when(inventaireRepo.verrouiller(8)).thenReturn(Optional.of(inv));
        when(inventaireRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(interimService.titulairesRemplacesPar(remplacant)).thenReturn(List.of(valideur));
    }

    @Test
    void validationTraceeAuNomDuTitulaire() {
        assertThrows(IllegalArgumentException.class, () -> service.valider(8, remplacant, sansRole, null));
        service.valider(8, remplacant, sansRole, 2);
        assertEquals(Statut.VALIDE, inv.getStatut());
        assertSame(remplacant, inv.getValidePar());
        assertSame(valideur, inv.getValidePour());
        assertTrue(service.consulteParInterim(inv, remplacant));
    }

    @Test
    void rejetTraceAuNomDuTitulaire() {
        service.rejeter(8, remplacant, sansRole, "À recompter", 2);
        assertEquals(Statut.EN_COURS, inv.getStatut());
        assertSame(valideur, inv.getEvenements().get(0).getTitulaire());
        assertNull(inv.getValidePour());
    }

    @Test
    void quatreYeuxEtRoleComplet() {
        when(interimService.titulairesRemplacesPar(auteur)).thenReturn(List.of(valideur));
        assertFalse(service.droits(inv, auteur, sansRole).autorise());
        when(interimService.titulairesRemplacesPar(remplacant)).thenReturn(List.of(personne(4, "MOYENS_GENERAUX")));
        assertFalse(service.droits(inv, remplacant, sansRole).autorise());
        assertFalse(service.consulteParInterim(inv, remplacant));
    }

    /** Rappel du matin : sans connexion. */
    @Test
    void aDeciderParInterimSansConnexion() {
        when(inventaireRepo.findByStatutInOrderByDateOuvertureAsc(List.of(Statut.SOUMIS))).thenReturn(List.of(inv));
        assertEquals(List.of(inv), service.aDeciderParInterim(remplacant, null, valideur));
    }
}
