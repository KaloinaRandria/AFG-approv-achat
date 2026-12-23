package afg.achat.afgApprovAchat.repository.demande;

import afg.achat.afgApprovAchat.model.demande.DemandeMere;
import afg.achat.afgApprovAchat.model.util.ModeTraitementEnum;
import afg.achat.afgApprovAchat.model.util.StatutDemande;
import afg.achat.afgApprovAchat.model.util.TypeDemande;
import afg.achat.afgApprovAchat.repository.util.RechercheTexte;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class DemandeMereSpec {

    private DemandeMereSpec() {}

    public static Specification<DemandeMere> build(SearchCriteria c) {
        return (root, query, cb) -> {

            // Éviter les doublons sur les joins (important pour COUNT)
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("demandeur", JoinType.LEFT);
            }
            Join<Object, Object> dmd = root.join("demandeur", JoinType.LEFT);

            List<Predicate> predicates = new ArrayList<>();

            // ── Plage de dates (toujours présente) ──────────────────────────
            predicates.add(cb.between(root.get("dateDemande"), c.dateFrom(), c.dateTo()));

            // ── Filtres texte ────────────────────────────────────────────────
            if (hasText(c.num()))
                predicates.add(likeCI(cb, root.get("id"), c.num()));

            if (hasText(c.demandeur())) {
                predicates.add(cb.or(
                        likeCI(cb, dmd.get("prenom"), c.demandeur()),
                        likeCI(cb, dmd.get("nom"),    c.demandeur())
                ));
            }

            if (hasText(c.type()))
                predicates.add(cb.equal(cb.lower(root.get("natureDemande").as(String.class)),
                        c.type().toLowerCase()));

            // Type de demande : les demandes sans type (antérieures) sont des demandes standard
            if (c.typeDemande() != null) {
                Predicate egal = cb.equal(root.get("typeDemande"), c.typeDemande());
                predicates.add(c.typeDemande() == TypeDemande.STANDARD
                        ? cb.or(egal, cb.isNull(root.get("typeDemande")))
                        : egal);
            }

            if (hasText(c.priorite()))
                predicates.add(cb.equal(cb.lower(root.get("priorite").as(String.class)),
                        c.priorite().toLowerCase()));

            // Motif : sans casse ni accents, mots dans n'importe quel ordre, une faute de frappe admise
            if (hasText(c.motif()))
                predicates.add(RechercheTexte.contientTolerant(cb, root.get("motifEvoque"), c.motif()));

            // ── Statut(s) ────────────────────────────────────────────────────
            if (c.statuts() != null && !c.statuts().isEmpty()) {
                predicates.add(root.get("statut").in(c.statuts()));
            } else if (c.statut() != null) {
                predicates.add(cb.equal(root.get("statut"), c.statut()));
            }

            // ── Refusées et annulées : masquées tant qu'on ne les demande pas par le filtre Statut ──
            if (c.masquerRefusees()) {
                predicates.add(cb.notEqual(root.get("statut"), StatutDemande.REFUSE));
                predicates.add(cb.notEqual(root.get("statut"), StatutDemande.ANNULEE));
            }

            // ── Brouillons : visibles uniquement par leur créateur ──────────
            if (c.brouillonsDe() != null) {
                predicates.add(cb.or(
                        cb.notEqual(root.get("statut"), StatutDemande.BROUILLON),
                        cb.equal(dmd.get("id"), c.brouillonsDe())
                ));
            }

            // ── Mode Traitement : Paiement direct ───────────────────────────
            if (Boolean.TRUE.equals(c.paiementDirectOnly())) {
                Join<Object, Object> mt = root.join("modeTraitement", JoinType.INNER);
                predicates.add(cb.equal(cb.lower(mt.get("libelle")), ModeTraitementEnum.PAIEMENT_DIRECT.getLibelle().toLowerCase()));
            }

            // ── Statut transmission finance ──────────────────────────────────
            if (c.statutsTransmissionFinance() != null && !c.statutsTransmissionFinance().isEmpty()) {
                predicates.add(root.get("statutTransmissionFinance").in(c.statutsTransmissionFinance()));
            } else if (c.statutTransmissionFinance() != null) {
                predicates.add(cb.equal(root.get("statutTransmissionFinance"), c.statutTransmissionFinance()));
            }

            // ── Déjà transmises à la Finance (écarte les annulées avant transmission) ──
            if (c.transmisesSeulement()) {
                predicates.add(cb.isNotNull(root.get("dateTransmissionFinance")));
            }

            // ── À traiter par intérim : seules, ou en plus de celles que l'utilisateur voit déjà ──
            Predicate interim = c.parInterim() == null ? cb.disjunction() : parInterim(c.parInterim(), root, dmd, cb);
            if (c.interimSeulement()) predicates.add(interim);

            // ── Restriction sur les demandeurs visibles ──────────────────────
            if (c.demandeurIds() != null && !c.demandeurIds().isEmpty()) {
                predicates.add(cb.or(dmd.get("id").in(c.demandeurIds()), interim));
            }

            // ── Logique backoffice : statuts du rôle OU mes propres demandes ─
            if (c.roleStatuts() != null && !c.roleStatuts().isEmpty()
                    && c.myVisibleIds() != null && !c.myVisibleIds().isEmpty()) {

                Predicate byRole = root.get("statut").in(c.roleStatuts());
                Predicate myOwn = dmd.get("id").in(c.myVisibleIds());
                if (c.statut() != null) {
                    myOwn = cb.and(myOwn, cb.equal(root.get("statut"), c.statut()));
                }
                predicates.add(cb.or(byRole, myOwn, interim));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    // ── Intérim ──────────────────────────────────────────────────────────────

    /**
     * Demandes qui attendent un titulaire remplacé.
     *
     * @param titulaireId {@code null} pour une suppléance (l'intérimaire est lui-même le demandeur)
     * @param etapes      statuts décidés par un rôle du titulaire
     * @param demandeurs  demandeurs dont le titulaire valide l'étape N+1
     */
    public record PerimetreInterim(Integer titulaireId, java.util.Set<Integer> etapes, java.util.Set<Integer> demandeurs) {}

    /** @param exclues demandes dont l'intérimaire a déjà décidé une autre étape */
    public record ParInterim(int interimaireId, List<PerimetreInterim> perimetres, List<String> exclues) {}

    private static Predicate parInterim(ParInterim p, Root<DemandeMere> root, Join<Object, Object> dmd, CriteriaBuilder cb) {
        List<Predicate> ou = new ArrayList<>();
        for (PerimetreInterim x : p.perimetres()) {
            List<Predicate> etapes = new ArrayList<>();
            if (!x.etapes().isEmpty()) etapes.add(root.get("statut").in(x.etapes()));
            if (!x.demandeurs().isEmpty()) {
                etapes.add(cb.and(cb.equal(root.get("statut"), StatutDemande.CREE), dmd.get("id").in(x.demandeurs())));
            }
            Predicate attendues = cb.or(etapes.toArray(new Predicate[0]));
            // Quatre yeux : ni la demande du titulaire, ni (plus bas) celle de l'intérimaire
            ou.add(x.titulaireId() == null ? attendues
                    : cb.and(attendues, cb.notEqual(dmd.get("id"), x.titulaireId())));
        }
        Predicate r = cb.and(cb.or(ou.toArray(new Predicate[0])), cb.notEqual(dmd.get("id"), p.interimaireId()));
        return p.exclues().isEmpty() ? r : cb.and(r, cb.not(root.get("id").in(p.exclues())));
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static Predicate likeCI(CriteriaBuilder cb, Path<String> path, String value) {
        return cb.like(cb.lower(cb.coalesce(path, "")),
                "%" + value.toLowerCase() + "%");
    }

    // ── Criteria record ──────────────────────────────────────────────────────

    public record SearchCriteria(
            String          num,
            String          demandeur,
            String          type,
            String          priorite,
            String          motif,
            Integer         statut,
            List<Integer>   statuts,
            Boolean         paiementDirectOnly,
            DemandeMere.StatutTransmissionFinance statutTransmissionFinance,
            List<DemandeMere.StatutTransmissionFinance> statutsTransmissionFinance,
            LocalDateTime   dateFrom,
            LocalDateTime   dateTo,
            List<Integer>   demandeurIds,
            List<Integer>   roleStatuts,
            Integer         myStatut,
            List<Integer>   myVisibleIds,
            TypeDemande     typeDemande,
            Integer         brouillonsDe,
            boolean         masquerRefusees,
            boolean         transmisesSeulement,
            ParInterim      parInterim,
            boolean         interimSeulement
    ) {
        // Builder statique
        public static Builder builder() { return new Builder(); }

        public static final class Builder {
            private String        num        = "";
            private String        demandeur  = "";
            private String        type       = "";
            private String        priorite   = "";
            private String        motif      = "";
            private Integer       statut     = null;
            private List<Integer> statuts    = null;
            private Boolean       paiementDirectOnly = false;
            private DemandeMere.StatutTransmissionFinance statutTransmissionFinance = null;
            private List<DemandeMere.StatutTransmissionFinance> statutsTransmissionFinance = null;
            private LocalDateTime dateFrom   = LocalDateTime.of(1900,1,1,0,0);
            private LocalDateTime dateTo     = LocalDateTime.of(2999,12,31,23,59,59);
            private List<Integer> demandeurIds  = null;
            private List<Integer> roleStatuts   = null;
            private Integer       myStatut      = null;
            private List<Integer> myVisibleIds  = null;
            private TypeDemande   typeDemande   = null;
            private Integer       brouillonsDe  = null;
            private boolean       masquerRefusees = false;
            private boolean       transmisesSeulement = false;
            private ParInterim    parInterim    = null;
            private boolean       interimSeulement = false;

            public Builder num(String v)              { num = v == null ? "" : v.trim(); return this; }
            public Builder demandeur(String v)        { demandeur = v == null ? "" : v.trim(); return this; }
            public Builder type(String v)             { type = v == null ? "" : v.trim(); return this; }
            /** Valeur de filtre ; vide ou inconnue = pas de filtre. */
            public Builder typeDemande(String v) {
                try {
                    typeDemande = TypeDemande.parse(v);
                } catch (IllegalArgumentException e) {
                    typeDemande = null;
                }
                return this;
            }
            public Builder priorite(String v)        { priorite = v == null ? "" : v.trim(); return this; }
            public Builder motif(String v)            { motif = v == null ? "" : v.trim(); return this; }
            public Builder statut(Integer v)          { statut = (v == null || v == 0) ? null : v; return this; }
            public Builder statuts(List<Integer> v)   { statuts = (v == null || v.isEmpty()) ? null : v; return this; }
            public Builder paiementDirectOnly(Boolean v) { paiementDirectOnly = Boolean.TRUE.equals(v); return this; }
            public Builder statutTransmissionFinance(DemandeMere.StatutTransmissionFinance v) { statutTransmissionFinance = v; return this; }
            public Builder statutsTransmissionFinance(List<DemandeMere.StatutTransmissionFinance> v) { statutsTransmissionFinance = (v == null || v.isEmpty()) ? null : v; return this; }
            public Builder dateFrom(LocalDateTime v)  { if (v != null) dateFrom = v; return this; }
            public Builder dateTo(LocalDateTime v)    { if (v != null) dateTo = v; return this; }
            public Builder demandeurIds(List<Integer> v)  { demandeurIds = v; return this; }
            public Builder roleStatuts(List<Integer> v)   { roleStatuts = v; return this; }
            public Builder myStatut(Integer v)            { myStatut = v; return this; }
            public Builder myVisibleIds(List<Integer> v)  { myVisibleIds = v; return this; }
            /** Les brouillons ne sont visibles que par leur créateur (cet utilisateur). */
            public Builder brouillonsDe(Integer v)        { brouillonsDe = v; return this; }
            /** Écarte les demandes refusées et annulées (liste des demandes sans filtre de statut). */
            public Builder masquerRefusees(boolean v)     { masquerRefusees = v; return this; }
            /** Paiements directs déjà transmis à la Finance, même annulés depuis. */
            public Builder transmisesSeulement(boolean v) { transmisesSeulement = v; return this; }

            /** Demandes à traiter par intérim, ajoutées à celles que l'utilisateur voit déjà. */
            public Builder parInterim(ParInterim v)       { parInterim = v; return this; }
            /** Uniquement les demandes à traiter par intérim. */
            public Builder interimSeulement(boolean v)    { interimSeulement = v; return this; }

            public SearchCriteria build() {
                return new SearchCriteria(num, demandeur, type, priorite, motif,
                        statut, statuts, paiementDirectOnly, statutTransmissionFinance, statutsTransmissionFinance,
                        dateFrom, dateTo, demandeurIds, roleStatuts, myStatut, myVisibleIds, typeDemande, brouillonsDe, masquerRefusees, transmisesSeulement,
                        parInterim, interimSeulement);
            }
        }
    }
}
