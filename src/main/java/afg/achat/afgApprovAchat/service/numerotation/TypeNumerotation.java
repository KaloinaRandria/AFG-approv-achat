package afg.achat.afgApprovAchat.service.numerotation;

import afg.achat.afgApprovAchat.model.perdiem.Mission;
import afg.achat.afgApprovAchat.service.securite.Habilitations;
import afg.achat.afgApprovAchat.service.util.IdGenerator;
import lombok.Getter;
import org.springframework.security.core.Authentication;

import java.time.LocalDate;

/** Documents dont le numéro de départ se règle à l'écran « Numérotation des documents ». */
@Getter
public enum TypeNumerotation {

    BON_COMMANDE("Bons de commande", "JJMMAAAA-n", "fa-file-invoice",
            "Attribué à la création d'un bon de commande par les Moyens Généraux. "
                    + "Le numéro d'un bon issu d'une demande se saisit sur le bon.") {
        @Override
        public String formater(int numero, LocalDate date) {
            return IdGenerator.formaterNumeroBC(numero, date);
        }

        @Override
        public boolean peutParametrer(Authentication auth) {
            return Habilitations.peutCreer(auth, Habilitations.MG, Habilitations.MG);
        }
    },

    ORDRE_MISSION("Ordres de mission", "NNN/AA", "fa-plane-departure",
            "Attribué à la validation de la mission par le S.G.") {
        @Override
        public String formater(int numero, LocalDate date) {
            return Mission.formaterNumero(numero, date.getYear());
        }

        @Override
        public boolean peutParametrer(Authentication auth) {
            return Habilitations.peutCreer(auth, Habilitations.RH);
        }
    };

    private final String libelle;
    private final String format;
    private final String icone;
    private final String aide;

    TypeNumerotation(String libelle, String format, String icone, String aide) {
        this.libelle = libelle;
        this.format = format;
        this.icone = icone;
        this.aide = aide;
    }

    /** Numéro complet, tel qu'il est imprimé sur le document. */
    public abstract String formater(int numero, LocalDate date);

    /** Bons de commande : Moyens Généraux ; ordres de mission : RH + MAKER ; l'administrateur règle tout. */
    public abstract boolean peutParametrer(Authentication auth);
}
