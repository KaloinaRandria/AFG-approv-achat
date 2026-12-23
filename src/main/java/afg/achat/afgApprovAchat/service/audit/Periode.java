package afg.achat.afgApprovAchat.service.audit;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Période de recherche, jours compris ; une borne absente laisse la période ouverte de ce côté. */
public record Periode(LocalDate du, LocalDate au) {

    private static final LocalDateTime DEBUT = LocalDate.of(1900, 1, 1).atStartOfDay();
    private static final LocalDateTime FIN = LocalDate.of(3000, 1, 1).atStartOfDay();

    /** Début inclus, jamais {@code null}. */
    public LocalDateTime debut() {
        return du == null ? DEBUT : du.atStartOfDay();
    }

    /** Fin exclue, jamais {@code null}. */
    public LocalDateTime fin() {
        return au == null ? FIN : au.plusDays(1).atStartOfDay();
    }
}
