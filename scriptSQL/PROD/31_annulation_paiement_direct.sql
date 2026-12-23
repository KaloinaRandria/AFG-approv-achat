-- ═════════════════════════════════════════════════════════════════════════════
-- 31 — Annulation d'un paiement direct avant son paiement
--
-- Le valideur des Moyens Généraux peut annuler une demande en paiement direct tant qu'elle n'est
-- pas payée, même déjà transmise à la Finance (qui en est prévenue par mail). Nouvelles valeurs :
--
--   demande_mere.statut_transmission_finance      ANNULEE
--   paiement_direct.statut                        ANNULE
--   historique_finance_demande.action_finance     PAIEMENT_ANNULE
--
-- Motif, auteur et date restent sur demande_mere (script 24) : aucune colonne ajoutée. Si une
-- contrainte CHECK limite les valeurs de ces colonnes, elle est remplacée.
--
-- Reprise : les demandes annulées avant ce script avaient laissé leur paiement « à transmettre » ;
-- il passe à ANNULE, et la demande à ANNULEE. Les demandes payées ne sont jamais modifiées.
-- v_piste_audit : reprise du script 30, avec le libellé de la nouvelle action.
--
-- Prérequis : 24 et 30. À exécuter AVANT de déployer la version d'achat qui écrit ces valeurs.
-- Sans effet sur afg-rh et AFG-process. Rejouable.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

-- Contraintes CHECK éventuelles (nom variable selon les bases) : remplacées seulement si elles existent
DO $$
DECLARE
    v RECORD;
    c RECORD;
    v_trouvee boolean;
BEGIN
    FOR v IN SELECT * FROM (VALUES
        ('demande_mere', 'statut_transmission_finance',
         '''NON_CONCERNEE'', ''A_TRANSMETTRE'', ''TRANSMISE_FINANCE'', ''PAYEE'', ''ANNULEE'''),
        ('paiement_direct', 'statut',
         '''A_TRANSMETTRE'', ''TRANSMISE_FINANCE'', ''PAYEE'', ''ANNULE'''),
        ('historique_finance_demande', 'action_finance',
         '''TRANSMISSION_FINANCE'', ''PAIEMENT_EFFECTUE'', ''PAIEMENT_ANNULE''')
    ) AS t (nom_table, colonne, valeurs)
    LOOP
        v_trouvee := false;
        FOR c IN
            SELECT con.conname
            FROM pg_constraint con
            JOIN pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = ANY (con.conkey)
            WHERE con.conrelid = ('public.' || v.nom_table)::regclass
              AND con.contype = 'c' AND a.attname = v.colonne
        LOOP
            EXECUTE format('ALTER TABLE public.%I DROP CONSTRAINT %I', v.nom_table, c.conname);
            v_trouvee := true;
        END LOOP;
        IF v_trouvee THEN
            EXECUTE format('ALTER TABLE public.%I ADD CONSTRAINT %I CHECK (%I IN (%s))',
                           v.nom_table, v.nom_table || '_' || v.colonne || '_check', v.colonne, v.valeurs);
        END IF;
    END LOOP;
END $$;

-- Reprise des demandes annulées (statut -2) avant ce script
UPDATE public.paiement_direct p
   SET statut = 'ANNULE'
  FROM public.demande_mere d
 WHERE d.id_demande_mere = p.id_demande_mere AND d.statut = -2
   AND p.statut IN ('A_TRANSMETTRE', 'TRANSMISE_FINANCE');

UPDATE public.demande_mere d
   SET statut_transmission_finance = 'ANNULEE'
  FROM public.paiement_direct p
 WHERE p.id_demande_mere = d.id_demande_mere AND d.statut = -2
   AND p.statut = 'ANNULE' AND d.statut_transmission_finance IS DISTINCT FROM 'ANNULEE';

-- ── Piste d'audit ───────────────────────────────────────────────────────────
-- domaine : DomaineAudit côté Java ; cible : identifiant ouvert par le lien vers la fiche.
-- Les demandes encore en brouillon (statut 2) n'y sont pas : seul leur auteur les voit.
CREATE OR REPLACE VIEW public.v_piste_audit AS
WITH personne AS (
    SELECT id_utilisateur AS id, concat_ws(' ', nom, prenom) AS nom FROM referentiel.utilisateur
), bc AS (
    SELECT id_bc_mere, COALESCE(numero, id_bc_mere) AS ref, description, id_createur, date_creation,
           id_soumis_par, date_soumission, id_valide_mg_par, date_validation_mg, id_valide_sg_par, date_validation_sg,
           id_cloture_reception_par, date_cloture_reception, motif_cloture_reception
    FROM public.bon_commande_mere
)
-- Demandes
SELECT 'DM-' || d.id_demande_mere AS id_ligne, d.date_demande AS date_action, 'DEMANDE'::text AS domaine,
       d.id_demande_mere::text AS reference, d.id_demande_mere::text AS cible,
       'Demande créée'::text AS action, p.nom::text AS auteur, d.motif_evoque::text AS detail
FROM public.demande_mere d LEFT JOIN personne p ON p.id = d.id_demandeur
WHERE d.statut <> 2
UNION ALL
SELECT 'VD-' || v.id_validation_demande, v.date_action, 'DEMANDE', v.id_demande_mere, v.id_demande_mere,
       CASE v.decision WHEN 'APPROUVE' THEN 'Approuvée' WHEN 'REFUSE' THEN 'Refusée' WHEN 'ANNULE' THEN 'Annulée'
                       ELSE v.decision END
       || CASE v.etape WHEN 1 THEN ' — N+1' WHEN 11 THEN ' — Moyens Généraux' WHEN 12 THEN ' — Contrôleur de gestion'
                       WHEN 13 THEN ' — D.F.C.' WHEN 14 THEN ' — S.G.' WHEN 20 THEN ' — CODEP' ELSE '' END,
       p.nom, v.commentaire
FROM public.validation_demande v LEFT JOIN personne p ON p.id = v.id_validateur
UNION ALL
-- Finance
SELECT 'HF-' || h.id_historique_finance_demande, h.date_action, 'FINANCE', h.id_demande_mere, h.id_demande_mere,
       CASE h.action_finance WHEN 'TRANSMISSION_FINANCE' THEN 'Transmise à la Finance'
                             WHEN 'PAIEMENT_EFFECTUE' THEN 'Paiement enregistré'
                             WHEN 'PAIEMENT_ANNULE' THEN 'Paiement direct annulé' ELSE h.action_finance END,
       p.nom, h.commentaire
FROM public.historique_finance_demande h LEFT JOIN personne p ON p.id = h.id_utilisateur
UNION ALL
-- Bons de commande
SELECT 'BC1-' || b.id_bc_mere, b.date_creation, 'BON_COMMANDE', b.ref, b.id_bc_mere, 'Bon de commande créé', p.nom, b.description
FROM bc b LEFT JOIN personne p ON p.id = b.id_createur
UNION ALL
SELECT 'BC2-' || b.id_bc_mere, b.date_soumission, 'BON_COMMANDE', b.ref, b.id_bc_mere, 'Soumis à validation', p.nom, NULL
FROM bc b LEFT JOIN personne p ON p.id = b.id_soumis_par WHERE b.date_soumission IS NOT NULL
UNION ALL
SELECT 'BC3-' || b.id_bc_mere, b.date_validation_mg, 'BON_COMMANDE', b.ref, b.id_bc_mere, 'Validé — Moyens Généraux', p.nom, NULL
FROM bc b LEFT JOIN personne p ON p.id = b.id_valide_mg_par WHERE b.date_validation_mg IS NOT NULL
UNION ALL
SELECT 'BC4-' || b.id_bc_mere, b.date_validation_sg, 'BON_COMMANDE', b.ref, b.id_bc_mere, 'Validé — S.G.', p.nom, NULL
FROM bc b LEFT JOIN personne p ON p.id = b.id_valide_sg_par WHERE b.date_validation_sg IS NOT NULL
UNION ALL
SELECT 'BC5-' || b.id_bc_mere, b.date_cloture_reception, 'BON_COMMANDE', b.ref, b.id_bc_mere, 'Reliquat abandonné',
       p.nom, b.motif_cloture_reception
FROM bc b LEFT JOIN personne p ON p.id = b.id_cloture_reception_par WHERE b.date_cloture_reception IS NOT NULL
UNION ALL
-- Livraisons : l'auteur de la saisie n'est pas enregistré
SELECT 'BL-' || l.id_bl_mere, l.date_reception, 'LIVRAISON', l.id_bl_mere, l.id_bl_mere, 'Livraison reçue', NULL,
       concat_ws(' — ', f.nom, 'bon de commande ' || b.ref, 'facture ' || NULLIF(l.id_facture, ''))
FROM public.bon_livraison_mere l
     LEFT JOIN public.fournisseur f ON f.id_fournisseur = l.id_fournisseur
     LEFT JOIN bc b ON b.id_bc_mere = l.id_bc_mere
UNION ALL
-- Sorties de stock
SELECT 'BS1-' || s.id_bon_sortie_mere, COALESCE(s.date_confirmation, s.date_creation), 'BON_SORTIE', s.numero_bs,
       s.id_bon_sortie_mere::text, 'Sortie de stock', p.nom, concat_ws(' — ', 'demande ' || s.id_demande_mere, s.commentaire)
FROM public.bon_sortie_mere s LEFT JOIN personne p ON p.id = s.id_cree_par
UNION ALL
SELECT 'BS2-' || s.id_bon_sortie_mere, s.date_annulation, 'BON_SORTIE', s.numero_bs, s.id_bon_sortie_mere::text,
       'Sortie annulée', p.nom, s.motif_annulation
FROM public.bon_sortie_mere s LEFT JOIN personne p ON p.id = s.id_annule_par WHERE s.date_annulation IS NOT NULL
UNION ALL
-- Inventaires
SELECT 'IN-' || e.id_inventaire_evenement, e.date_evenement, 'INVENTAIRE', i.reference, i.id_inventaire::text,
       CASE e.action WHEN 'OUVERTURE' THEN 'Inventaire ouvert' WHEN 'SOUMISSION' THEN 'Inventaire soumis'
                     WHEN 'REJET' THEN 'Inventaire rejeté' WHEN 'VALIDATION' THEN 'Inventaire validé'
                     WHEN 'ANNULATION' THEN 'Inventaire annulé' ELSE e.action END,
       p.nom, e.commentaire
FROM public.inventaire_evenement e
     JOIN public.inventaire i ON i.id_inventaire = e.id_inventaire
     LEFT JOIN personne p ON p.id = e.id_utilisateur
UNION ALL
-- Missions
SELECT 'VM-' || v.id_validation_mission, v.date_decision, 'MISSION', v.id_mission, v.id_mission,
       CASE v.decision WHEN 'SOUMISSION' THEN 'Mission soumise' WHEN 'APPROBATION' THEN 'Mission approuvée'
                       WHEN 'REFUS' THEN 'Mission refusée' WHEN 'RENVOI' THEN 'Mission renvoyée au RH'
                       WHEN 'PAIEMENT' THEN 'Per diem réglé' WHEN 'REGULARISATION' THEN 'Décompte de retour saisi'
                       WHEN 'ANNULATION' THEN 'Mission annulée' ELSE v.decision END
       || CASE v.etape WHEN 'VALIDATION_DRH' THEN ' — D.R.H.' WHEN 'REGULARISATION_DRH' THEN ' — D.R.H.'
                       WHEN 'VALIDATION_CG' THEN ' — Contrôleur de gestion' WHEN 'VALIDATION_SG' THEN ' — S.G. ou D.G.'
                       ELSE '' END,
       p.nom, v.commentaire
FROM public.validation_mission v LEFT JOIN personne p ON p.id = v.id_acteur
UNION ALL
-- Barème des per diem
SELECT 'BP1-' || b.id_bareme_per_diem, b.date_proposition, 'BAREME', 'Taux n° ' || b.id_bareme_per_diem, NULL,
       'Taux proposé', p.nom, concat_ws(' — ', b.montant || ' ' || dv.acronyme || ' par jour', b.motif)
FROM public.bareme_per_diem b
     LEFT JOIN public.devise dv ON dv.id_devise = b.id_devise
     LEFT JOIN personne p ON p.id = b.id_propose_par
WHERE b.date_proposition IS NOT NULL
UNION ALL
SELECT 'BP2-' || b.id_bareme_per_diem, b.date_traitement, 'BAREME', 'Taux n° ' || b.id_bareme_per_diem, NULL,
       CASE b.statut WHEN 'VALIDE' THEN 'Taux validé' WHEN 'REJETE' THEN 'Taux rejeté' WHEN 'ANNULE' THEN 'Taux annulé'
                     ELSE 'Taux traité' END,
       p.nom, concat_ws(' — ', b.montant || ' ' || dv.acronyme || ' par jour', b.commentaire_traitement)
FROM public.bareme_per_diem b
     LEFT JOIN public.devise dv ON dv.id_devise = b.id_devise
     LEFT JOIN personne p ON p.id = b.id_traite_par
WHERE b.date_traitement IS NOT NULL
UNION ALL
-- Référentiels : ancienne et nouvelle valeur
SELECT 'AH-' || h.id, h.date_modification, 'ARTICLE', h.code_article, h.code_article, 'Modification — ' || h.champ_modifie,
       h.modifie_par, concat(COALESCE(NULLIF(h.ancienne_valeur, ''), '(vide)'), ' → ', COALESCE(NULLIF(h.nouvelle_valeur, ''), '(vide)'))
FROM public.article_historique h
UNION ALL
SELECT 'FH-' || h.id, h.date_modification, 'FOURNISSEUR', f.nom, f.nom, 'Modification — ' || h.champ_modifie,
       h.modifie_par, concat(COALESCE(NULLIF(h.ancienne_valeur, ''), '(vide)'), ' → ', COALESCE(NULLIF(h.nouvelle_valeur, ''), '(vide)'))
FROM public.fournisseur_historique h LEFT JOIN public.fournisseur f ON f.id_fournisseur = h.id_fournisseur
UNION ALL
SELECT 'DH-' || h.id, h.date_modification, 'DEVISE', dv.acronyme, NULL, 'Cours modifié', h.modifie_par,
       concat(h.ancien_cours_ariary, ' → ', h.nouveau_cours_ariary)
FROM public.devise_historique h LEFT JOIN public.devise dv ON dv.id_devise = h.id_devise
UNION ALL
-- Comptes : les rôles demandés remplacent tous les rôles précédents du compte
SELECT 'DC1-' || c.id_demande_compte, c.date_demande, 'COMPTE', c.libelle_cible, NULL,
       CASE c.type_demande WHEN 'CREATION' THEN 'Création demandée' WHEN 'MODIFICATION' THEN 'Modification demandée'
                           WHEN 'ACTIVATION' THEN 'Réactivation demandée' WHEN 'DESACTIVATION' THEN 'Désactivation demandée'
                           ELSE c.type_demande END,
       p.nom, r.roles
FROM referentiel.demande_compte c
     LEFT JOIN personne p ON p.id = c.id_demandeur
     LEFT JOIN LATERAL (
         SELECT 'Rôles demandés : ' || string_agg(ro.role, ', ' ORDER BY ro.role) AS roles
         FROM public.role ro
         WHERE c.donnees LIKE '{%' AND c.donnees::jsonb -> 'roleIds' @> to_jsonb(ro.id_role)
     ) r ON TRUE
UNION ALL
SELECT 'DC2-' || c.id_demande_compte, c.date_decision, 'COMPTE', c.libelle_cible, NULL,
       CASE c.statut WHEN 'VALIDEE' THEN 'Demande de compte validée' WHEN 'REJETEE' THEN 'Demande de compte rejetée'
                     WHEN 'ANNULEE' THEN 'Demande de compte annulée' ELSE c.statut END,
       p.nom, c.motif_rejet
FROM referentiel.demande_compte c LEFT JOIN personne p ON p.id = c.id_decideur WHERE c.date_decision IS NOT NULL
UNION ALL
-- Paramètres : seule la dernière modification est connue ; jamais de mot de passe ici
SELECT 'PA-' || a.code, a.date_modification, 'PARAMETRE', a.code, NULL, 'Dernière modification du paramètre', p.nom, NULL
FROM public.parametre_application a LEFT JOIN personne p ON p.id = a.id_modifie_par
UNION ALL
SELECT 'MP-' || m.id, m.date_modification, 'PARAMETRE', m.username, NULL, 'Mot de passe de la messagerie changé', p.nom, NULL
FROM public.mail_password_history m LEFT JOIN personne p ON p.id = m.modifie_par;

COMMENT ON VIEW public.v_piste_audit IS
    'Historiques de l''application achat réunis, en lecture ; écran Piste d''audit';

COMMIT;

-- Contrôle : demandes annulées dont le paiement ne l'est pas (attendu : aucune ligne)
SELECT d.id_demande_mere, d.statut_transmission_finance, p.statut
FROM public.demande_mere d JOIN public.paiement_direct p ON p.id_demande_mere = d.id_demande_mere
WHERE d.statut = -2 AND p.statut <> 'ANNULE';
