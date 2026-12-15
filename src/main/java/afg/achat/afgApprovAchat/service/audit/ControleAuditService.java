package afg.achat.afgApprovAchat.service.audit;

import afg.achat.afgApprovAchat.model.audit.DomaineAudit;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Exécute les contrôles automatiques ({@link ControleAudit}), en lecture. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ControleAuditService {

    private final JdbcTemplate jdbc;

    /** Nombre de constats de chaque contrôle ; la période ne s'applique qu'aux constats datés. */
    public Map<ControleAudit, Long> compter(Periode periode) {
        Map<ControleAudit, Long> nombres = new EnumMap<>(ControleAudit.class);
        for (ControleAudit c : ControleAudit.values()) nombres.put(c, compter(c, periode));
        return nombres;
    }

    /** Constats, les plus récents d'abord. */
    public Page<Constat> rechercher(ControleAudit controle, Periode periode, Pageable pageable) {
        List<Object> parametres = new ArrayList<>(bornes(controle, periode));
        parametres.add(pageable.getPageSize());
        parametres.add(pageable.getOffset());
        List<Constat> constats = jdbc.query("SELECT *" + source(controle)
                + " ORDER BY date_constat DESC NULLS LAST, reference, detail, personne LIMIT ? OFFSET ?", (rs, n) -> {
            Timestamp date = rs.getTimestamp("date_constat");
            double valeur = rs.getDouble("montant");
            Double montant = rs.wasNull() ? null : valeur;
            return new Constat(date == null ? null : date.toLocalDateTime(),
                    DomaineAudit.valueOf(rs.getString("domaine")), rs.getString("cible"), rs.getString("reference"),
                    rs.getString("personne"), rs.getString("detail"), montant);
        }, parametres.toArray());
        return new PageImpl<>(constats, pageable, compter(controle, periode));
    }

    private long compter(ControleAudit controle, Periode periode) {
        Long n = jdbc.queryForObject("SELECT count(*)" + source(controle), Long.class, bornes(controle, periode).toArray());
        return n == null ? 0 : n;
    }

    private static String source(ControleAudit controle) {
        return " FROM (" + controle.getRequete() + ") c"
                + (controle.isPeriode() ? " WHERE date_constat >= ? AND date_constat < ?" : "");
    }

    private static List<Object> bornes(ControleAudit controle, Periode periode) {
        return controle.isPeriode()
                ? List.of(Timestamp.valueOf(periode.debut()), Timestamp.valueOf(periode.fin())) : List.of();
    }
}
