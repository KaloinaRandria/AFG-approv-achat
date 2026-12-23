package afg.achat.afgApprovAchat.service.audit;

/**
 * Contrôles automatiques de l'audit. Chacun est une requête en lecture qui renvoie les mêmes
 * colonnes : {@code date_constat, domaine, cible, reference, personne, detail, montant} (ariary).
 * Un constat est un point à examiner, pas une anomalie établie.
 *
 * <p>Ajouter un contrôle = ajouter une constante : la page, le compteur et l'extraction suivent.</p>
 */
public enum ControleAudit {

    AUTO_DECISION("Décision sur son propre dossier",
            "La personne qui approuve ou paie est aussi celle qui a demandé, saisi ou soumis. "
                    + "La règle des quatre yeux l'interdit, sauf pour l'administrateur.", true, """
            SELECT v.date_action AS date_constat, 'DEMANDE' AS domaine, d.id_demande_mere AS cible,
                   d.id_demande_mere AS reference, concat_ws(' ', u.nom, u.prenom) AS personne,
                   CASE WHEN v.id_validateur = d.id_demandeur THEN 'Demandeur et valideur à l''étape '
                        ELSE 'Demande du titulaire remplacé, validée par son intérimaire à l''étape ' END || CASE v.etape WHEN 1 THEN 'N+1' WHEN 11 THEN 'Moyens Généraux'
                       WHEN 12 THEN 'Contrôleur de gestion' WHEN 13 THEN 'D.F.C.' WHEN 14 THEN 'S.G.'
                       WHEN 20 THEN 'CODEP' ELSE v.etape::text END AS detail,
                   d.total_estime_ariary AS montant
            FROM public.validation_demande v
                 JOIN public.demande_mere d ON d.id_demande_mere = v.id_demande_mere
                 JOIN referentiel.utilisateur u ON u.id_utilisateur = v.id_validateur
            WHERE v.decision = 'APPROUVE' AND d.id_demandeur IN (v.id_validateur, v.id_titulaire)
            UNION ALL
            SELECT b.date_validation_mg, 'BON_COMMANDE', b.id_bc_mere, COALESCE(b.numero, b.id_bc_mere),
                   concat_ws(' ', u.nom, u.prenom), CASE WHEN b.id_valide_mg_par IN (b.id_createur, b.id_soumis_par)
                        THEN 'A saisi ou soumis le bon et l''a validé pour les Moyens Généraux'
                        ELSE 'Bon du titulaire remplacé, validé par son intérimaire pour les Moyens Généraux' END,
                   b.montant_ttc_ariary
            FROM public.bon_commande_mere b JOIN referentiel.utilisateur u ON u.id_utilisateur = b.id_valide_mg_par
            WHERE b.id_valide_mg_par IN (b.id_createur, b.id_soumis_par) OR b.id_valide_mg_pour IN (b.id_createur, b.id_soumis_par)
            UNION ALL
            SELECT b.date_validation_sg, 'BON_COMMANDE', b.id_bc_mere, COALESCE(b.numero, b.id_bc_mere),
                   concat_ws(' ', u.nom, u.prenom), CASE WHEN b.id_valide_sg_par IN (b.id_createur, b.id_soumis_par, b.id_valide_mg_par)
                        THEN 'A saisi, soumis ou déjà validé le bon et l''a validé pour le S.G.'
                        ELSE 'Bon du titulaire remplacé, validé par son intérimaire pour le S.G.' END,
                   b.montant_ttc_ariary
            FROM public.bon_commande_mere b JOIN referentiel.utilisateur u ON u.id_utilisateur = b.id_valide_sg_par
            WHERE b.id_valide_sg_par IN (b.id_createur, b.id_soumis_par, b.id_valide_mg_par)
               OR b.id_valide_sg_pour IN (b.id_createur, b.id_soumis_par)
            UNION ALL
            SELECT p.date_paiement, 'FINANCE', d.id_demande_mere, d.id_demande_mere, concat_ws(' ', u.nom, u.prenom),
                   CASE WHEN p.id_paye_par = d.id_demandeur THEN 'Demandeur et auteur du paiement'
                        ELSE 'A transmis la demande à la Finance et enregistré le paiement' END,
                   COALESCE(p.montant_paye_ariary, d.total_estime_ariary)
            FROM public.paiement_direct p
                 JOIN public.demande_mere d ON d.id_demande_mere = p.id_demande_mere
                 JOIN referentiel.utilisateur u ON u.id_utilisateur = p.id_paye_par
            WHERE p.statut = 'PAYEE' AND p.id_paye_par IN (d.id_demandeur, p.id_transmis_par)
            UNION ALL
            SELECT v.date_decision, 'MISSION', m.id_mission, m.id_mission, concat_ws(' ', u.nom, u.prenom),
                   CASE WHEN v.id_acteur = m.id_missionnaire THEN 'Missionnaire et ' WHEN v.id_acteur = m.id_saisi_par
                        THEN 'A saisi la mission et ' ELSE 'Mission du titulaire remplacé, intérimaire ' END
                       || CASE v.decision WHEN 'PAIEMENT' THEN 'auteur du paiement' ELSE 'valideur' END,
                   NULL
            FROM public.validation_mission v
                 JOIN public.mission m ON m.id_mission = v.id_mission
                 JOIN referentiel.utilisateur u ON u.id_utilisateur = v.id_acteur
            WHERE v.decision IN ('APPROBATION', 'PAIEMENT') AND (v.id_acteur IN (m.id_missionnaire, m.id_saisi_par)
                                                                OR v.id_titulaire IN (m.id_missionnaire, m.id_saisi_par))
            UNION ALL
            SELECT i.date_cloture, 'INVENTAIRE', i.id_inventaire::text, i.reference, concat_ws(' ', u.nom, u.prenom),
                   'A ouvert ou soumis l''inventaire et l''a validé', NULL
            FROM public.inventaire i JOIN referentiel.utilisateur u ON u.id_utilisateur = i.id_valide_par
            WHERE i.id_valide_par IN (i.id_cree_par, i.id_soumis_par)
            UNION ALL
            SELECT e.date_evenement, 'INVENTAIRE', i.id_inventaire::text, i.reference, concat_ws(' ', u.nom, u.prenom),
                   'Inventaire du titulaire remplacé, validé par son intérimaire', NULL
            FROM public.inventaire_evenement e
                 JOIN public.inventaire i ON i.id_inventaire = e.id_inventaire
                 JOIN referentiel.utilisateur u ON u.id_utilisateur = e.id_utilisateur
            WHERE e.action = 'VALIDATION' AND e.id_titulaire IN (i.id_cree_par, i.id_soumis_par)
            UNION ALL
            SELECT b.date_traitement, 'BAREME', NULL, 'Taux n° ' || b.id_bareme_per_diem, concat_ws(' ', u.nom, u.prenom),
                   'A proposé le taux et l''a validé', NULL
            FROM public.bareme_per_diem b JOIN referentiel.utilisateur u ON u.id_utilisateur = b.id_traite_par
            WHERE b.statut = 'VALIDE' AND b.id_traite_par = b.id_propose_par
            UNION ALL
            SELECT c.date_decision, 'COMPTE', NULL, c.libelle_cible, concat_ws(' ', u.nom, u.prenom),
                   CASE WHEN c.id_decideur = c.id_demandeur THEN 'A demandé le changement de compte et l''a validé'
                        ELSE 'A validé un changement de son propre compte' END, NULL
            FROM referentiel.demande_compte c JOIN referentiel.utilisateur u ON u.id_utilisateur = c.id_decideur
            WHERE c.statut = 'VALIDEE' AND c.id_decideur IN (c.id_demandeur, c.id_utilisateur_cible)
            UNION ALL
            SELECT i.date_decision, 'INTERIM', NULL, 'Intérim n° ' || i.id_interim, concat_ws(' ', u.nom, u.prenom),
                   'A validé un intérim qu''elle a déclaré ou qui la concerne', NULL
            FROM referentiel.interim i JOIN referentiel.utilisateur u ON u.id_utilisateur = i.id_decide_par
            WHERE i.statut IN ('VALIDE', 'REVOQUE') AND i.id_decide_par IN (i.id_saisi_par, i.id_titulaire, i.id_interimaire)
            """),

    /** L'envoi au CODEP (étape 20) est tenu par les Moyens Généraux : il ne compte pas comme une étape de plus. */
    MEME_VALIDEUR("Même valideur à plusieurs étapes",
            "Une seule personne a décidé d'au moins deux étapes franchies du circuit. L'étape CODEP, "
                    + "enregistrée par les Moyens Généraux, n'est pas comptée.", true, """
            SELECT max(v.date_action) AS date_constat, 'DEMANDE' AS domaine, d.id_demande_mere AS cible,
                   d.id_demande_mere AS reference, concat_ws(' ', u.nom, u.prenom) AS personne,
                   'Étapes : ' || string_agg(DISTINCT CASE v.etape WHEN 1 THEN '1. N+1' WHEN 11 THEN '2. Moyens Généraux'
                       WHEN 12 THEN '3. Contrôleur de gestion' WHEN 13 THEN '4. D.F.C.' WHEN 14 THEN '5. S.G.'
                       ELSE v.etape::text END, ', ') AS detail,
                   d.total_estime_ariary AS montant
            FROM (
                -- La décision d'une étape est sa dernière ligne : les autres tracent des modifications
                SELECT DISTINCT ON (x.id_demande_mere, x.etape) x.*
                FROM public.validation_demande x
                WHERE x.decision = 'APPROUVE' AND x.etape <> 20
                ORDER BY x.id_demande_mere, x.etape, x.date_action DESC, x.id_validation_demande DESC
            ) v
                 JOIN public.demande_mere d ON d.id_demande_mere = v.id_demande_mere
                 JOIN referentiel.utilisateur u ON u.id_utilisateur = v.id_validateur
            WHERE v.etape <> d.statut
              AND NOT EXISTS (SELECT 1 FROM public.validation_demande r WHERE r.id_demande_mere = v.id_demande_mere
                              AND r.etape = v.etape AND r.decision = 'REFUSE')
            GROUP BY d.id_demande_mere, u.id_utilisateur
            HAVING count(DISTINCT v.etape) > 1
            """),

    INTERIM_HORS_PERIODE("Décision par intérim hors période",
            "Une décision a été prise au nom d'un titulaire sans intérim validé entre ces deux personnes à cette date.",
            true, """
            SELECT x.date_action AS date_constat, x.domaine, x.cible, x.reference,
                   concat_ws(' ', u.nom, u.prenom) AS personne,
                   'Par intérim de ' || concat_ws(' ', t.nom, t.prenom) AS detail, x.montant
            FROM (
                SELECT v.date_action, 'DEMANDE' AS domaine, d.id_demande_mere AS cible, d.id_demande_mere AS reference,
                       v.id_validateur AS id_acteur, v.id_titulaire, d.total_estime_ariary AS montant
                FROM public.validation_demande v JOIN public.demande_mere d ON d.id_demande_mere = v.id_demande_mere
                UNION ALL
                SELECT b.date_validation_mg, 'BON_COMMANDE', b.id_bc_mere, COALESCE(b.numero, b.id_bc_mere),
                       b.id_valide_mg_par, b.id_valide_mg_pour, b.montant_ttc_ariary FROM public.bon_commande_mere b
                UNION ALL
                SELECT b.date_validation_sg, 'BON_COMMANDE', b.id_bc_mere, COALESCE(b.numero, b.id_bc_mere),
                       b.id_valide_sg_par, b.id_valide_sg_pour, b.montant_ttc_ariary FROM public.bon_commande_mere b
                UNION ALL
                SELECT v.date_decision, 'MISSION', v.id_mission, v.id_mission, v.id_acteur, v.id_titulaire, NULL
                FROM public.validation_mission v
                UNION ALL
                SELECT e.date_evenement, 'INVENTAIRE', i.id_inventaire::text, i.reference, e.id_utilisateur, e.id_titulaire, NULL
                FROM public.inventaire_evenement e JOIN public.inventaire i ON i.id_inventaire = e.id_inventaire
            ) x
                 JOIN referentiel.utilisateur u ON u.id_utilisateur = x.id_acteur
                 JOIN referentiel.utilisateur t ON t.id_utilisateur = x.id_titulaire
            WHERE NOT EXISTS (
                SELECT 1 FROM referentiel.interim i
                WHERE i.id_titulaire = x.id_titulaire AND i.id_interimaire = x.id_acteur
                  AND i.statut IN ('VALIDE', 'REVOQUE')
                  AND x.date_action::date BETWEEN i.date_debut AND i.date_fin
                  AND i.date_decision <= x.date_action
                  AND (i.date_revocation IS NULL OR i.date_revocation >= x.date_action))
            """),

    FRACTIONNEMENT("Achats peut-être fractionnés",
            "Même demandeur et même article dans plusieurs demandes à sept jours d'intervalle au plus, ou plusieurs "
                    + "bons de commande au même fournisseur dans ce délai. Demandes refusées ou annulées, articles "
                    + "sortis du stock et bons non validés exclus.", true, """
            SELECT max(x.date_demande) AS date_constat, 'DEMANDE' AS domaine, max(x.id_demande_mere) AS cible,
                   max(x.id_demande_mere) AS reference, concat_ws(' ', u.nom, u.prenom) AS personne,
                   concat(a.designation, ' : ', count(DISTINCT x.id_demande_mere), ' demandes du ',
                          to_char(min(x.date_demande), 'DD/MM/YYYY'), ' au ', to_char(max(x.date_demande), 'DD/MM/YYYY'),
                          ' (', string_agg(DISTINCT x.id_demande_mere, ', '), ')') AS detail,
                   sum(x.montant) AS montant
            FROM (
                SELECT y.*, sum(y.debut) OVER (PARTITION BY y.id_demandeur, y.id_article ORDER BY y.date_demande, y.id_demande_mere
                                               ROWS UNBOUNDED PRECEDING) AS serie
                FROM (
                    SELECT d.id_demande_mere, d.id_demandeur, d.date_demande, f.id_article,
                           f.montant * CASE WHEN dv.acronyme IS NULL OR dv.acronyme = 'MGA' THEN 1 ELSE d.taux_change END AS montant,
                           CASE WHEN d.date_demande - lag(d.date_demande) OVER (PARTITION BY d.id_demandeur, f.id_article
                                     ORDER BY d.date_demande, d.id_demande_mere) <= INTERVAL '7 days' THEN 0 ELSE 1 END AS debut
                    FROM public.demande_mere d
                         JOIN (SELECT id_demande_mere, id_article, sum(COALESCE(montant_achat, montant_estime)) AS montant
                               FROM public.demande_fille
                               WHERE id_article IS NOT NULL AND COALESCE(quantite_achat, quantite) > 0
                               GROUP BY id_demande_mere, id_article) f ON f.id_demande_mere = d.id_demande_mere
                         LEFT JOIN public.devise dv ON dv.id_devise = d.id_devise
                    WHERE d.statut NOT IN (2, -1, -2)
                ) y
            ) x
                 JOIN public.article a ON a.id_article = x.id_article
                 JOIN referentiel.utilisateur u ON u.id_utilisateur = x.id_demandeur
            GROUP BY x.id_demandeur, x.id_article, x.serie, u.nom, u.prenom, a.designation
            HAVING count(DISTINCT x.id_demande_mere) > 1
            UNION ALL
            SELECT max(x.date_creation), 'BON_COMMANDE', max(x.id_bc_mere), max(x.ref), NULL::text,
                   concat(x.nom, ' : ', count(*), ' bons de commande du ', to_char(min(x.date_creation), 'DD/MM/YYYY'), ' au ',
                          to_char(max(x.date_creation), 'DD/MM/YYYY'), ' (', string_agg(x.ref, ', ' ORDER BY x.date_creation), ')'),
                   sum(x.montant_ttc_ariary)
            FROM (
                SELECT y.*,
                       sum(y.debut) OVER (PARTITION BY y.id_fournisseur ORDER BY y.date_creation, y.id_bc_mere
                                          ROWS UNBOUNDED PRECEDING) AS serie
                FROM (
                    SELECT b.id_bc_mere, COALESCE(b.numero, b.id_bc_mere) AS ref, b.id_fournisseur, f.nom, b.date_creation,
                           b.montant_ttc_ariary,
                           CASE WHEN b.date_creation - lag(b.date_creation) OVER (PARTITION BY b.id_fournisseur
                                     ORDER BY b.date_creation, b.id_bc_mere) <= INTERVAL '7 days' THEN 0 ELSE 1 END AS debut
                    FROM public.bon_commande_mere b JOIN public.fournisseur f ON f.id_fournisseur = b.id_fournisseur
                    WHERE b.statut = 'VALIDE'
                ) y
            ) x
            GROUP BY x.id_fournisseur, x.nom, x.serie
            HAVING count(*) > 1
            """),

    DOUBLON_FOURNISSEUR("Fournisseurs en double",
            "Même nom (sans tenir compte des majuscules, espaces et ponctuation), même e-mail ou même téléphone. "
                    + "État actuel, sans période.", false, """
            SELECT NULL::timestamp AS date_constat, 'FOURNISSEUR' AS domaine, min(f.nom) AS cible, min(f.nom) AS reference,
                   NULL::text AS personne,
                   concat('Même nom : ', string_agg(concat(f.nom, ' (n° ', f.id_fournisseur, ')'), ', ' ORDER BY f.id_fournisseur)) AS detail,
                   NULL::double precision AS montant
            FROM public.fournisseur f
            WHERE regexp_replace(f.nom, '[^[:alnum:]]', '', 'g') <> ''
            GROUP BY lower(regexp_replace(f.nom, '[^[:alnum:]]', '', 'g')) HAVING count(*) > 1
            UNION ALL
            SELECT NULL, 'FOURNISSEUR', min(f.nom), min(f.nom), NULL,
                   concat('Même e-mail ', lower(trim(f.mail)), ' : ',
                          string_agg(concat(f.nom, ' (n° ', f.id_fournisseur, ')'), ', ' ORDER BY f.id_fournisseur)), NULL
            FROM public.fournisseur f WHERE f.mail LIKE '%@%'
            GROUP BY lower(trim(f.mail)) HAVING count(*) > 1
            UNION ALL
            SELECT NULL, 'FOURNISSEUR', min(f.nom), min(f.nom), NULL,
                   concat('Même téléphone ', min(f.contact), ' : ',
                          string_agg(concat(f.nom, ' (n° ', f.id_fournisseur, ')'), ', ' ORDER BY f.id_fournisseur)), NULL
            FROM public.fournisseur f WHERE length(regexp_replace(f.contact, '[^0-9]', '', 'g')) >= 7
            GROUP BY regexp_replace(f.contact, '[^0-9]', '', 'g') HAVING count(*) > 1
            """),

    ECART_LIVRAISON("Écarts entre commande et livraison",
            "Quantité reçue supérieure à la commande, prix livré différent du prix commandé, reliquat abandonné "
                    + "ou livraison attendue dont la date est passée.", true, """
            SELECT max(l.date_reception) AS date_constat, 'BON_COMMANDE' AS domaine, b.id_bc_mere AS cible,
                   COALESCE(b.numero, b.id_bc_mere) AS reference, NULL::text AS personne,
                   concat('Reçu plus que commandé — ', COALESCE(bf.designation, a.designation), ' : ', sum(lf.quantite_recu),
                          ' reçus pour ', bf.quantite_commandee, ' commandés') AS detail,
                   NULL::double precision AS montant
            FROM public.bon_livraison_fille lf
                 JOIN public.bon_livraison_mere l ON l.id_bl_mere = lf.id_bl_mere
                 JOIN public.bon_commande_fille bf ON bf.id_bc_fille = lf.id_bc_fille
                 JOIN public.bon_commande_mere b ON b.id_bc_mere = bf.id_bc_mere
                 LEFT JOIN public.article a ON a.id_article = lf.id_article
            GROUP BY b.id_bc_mere, b.numero, bf.id_bc_fille, bf.designation, a.designation, bf.quantite_commandee
            HAVING sum(lf.quantite_recu) > bf.quantite_commandee + 0.001
            UNION ALL
            SELECT l.date_reception, 'LIVRAISON', l.id_bl_mere, l.id_bl_mere, NULL,
                   concat('Prix différent de la commande ', COALESCE(b.numero, b.id_bc_mere), ' — ',
                          COALESCE(bf.designation, a.designation), ' : ', lf.prix_unitaire, ' livré pour ', bf.prix_unitaire_ht,
                          ' commandé (', COALESCE(dv.acronyme, 'MGA'), ' HT)'),
                   (lf.prix_unitaire - bf.prix_unitaire_ht) * lf.quantite_recu
                       * CASE WHEN dv.acronyme IS NULL OR dv.acronyme = 'MGA' THEN 1 ELSE b.taux_change END
            FROM public.bon_livraison_fille lf
                 JOIN public.bon_livraison_mere l ON l.id_bl_mere = lf.id_bl_mere
                 JOIN public.bon_commande_fille bf ON bf.id_bc_fille = lf.id_bc_fille
                 JOIN public.bon_commande_mere b ON b.id_bc_mere = bf.id_bc_mere
                 LEFT JOIN public.devise dv ON dv.id_devise = b.id_devise
                 LEFT JOIN public.article a ON a.id_article = lf.id_article
            WHERE abs(lf.prix_unitaire - bf.prix_unitaire_ht) > 0.01
            UNION ALL
            SELECT b.date_cloture_reception, 'BON_COMMANDE', b.id_bc_mere, COALESCE(b.numero, b.id_bc_mere),
                   concat_ws(' ', u.nom, u.prenom), concat('Reliquat abandonné : ', b.motif_cloture_reception), NULL
            FROM public.bon_commande_mere b LEFT JOIN referentiel.utilisateur u ON u.id_utilisateur = b.id_cloture_reception_par
            WHERE b.statut_reception = 'SOLDE'
            UNION ALL
            SELECT b.date_livraison_prevue, 'BON_COMMANDE', b.id_bc_mere, COALESCE(b.numero, b.id_bc_mere), NULL,
                   concat('Livraison prévue le ', to_char(b.date_livraison_prevue, 'DD/MM/YYYY'), ', non reçue ou incomplète'),
                   b.montant_ttc_ariary
            FROM public.bon_commande_mere b
            WHERE b.statut = 'VALIDE' AND COALESCE(b.statut_reception, 'NON_RECU') IN ('NON_RECU', 'PARTIELLEMENT_RECU')
              AND b.date_livraison_prevue < current_date
            """),

    LIVRAISON_SANS_COMMANDE("Livraisons sans bon de commande",
            "Bon de livraison saisi directement, sans bon de commande validé à l'origine.", true, """
            SELECT l.date_reception AS date_constat, 'LIVRAISON' AS domaine, l.id_bl_mere AS cible, l.id_bl_mere AS reference,
                   NULL::text AS personne,
                   concat_ws(' — ', COALESCE(f.nom, 'Fournisseur non renseigné'), 'facture ' || NULLIF(l.id_facture, ''),
                             NULLIF(l.description, '')) AS detail,
                   l.total_prix_ariary AS montant
            FROM public.bon_livraison_mere l LEFT JOIN public.fournisseur f ON f.id_fournisseur = l.id_fournisseur
            WHERE l.id_bc_mere IS NULL
            """),

    ECART_PAIEMENT("Écarts de paiement",
            "Montant payé différent du total de la demande, paiement d'une demande qui n'est pas validée, ou taux "
                    + "du paiement éloigné de plus de 2 % du dernier cours enregistré à cette date. Paiements directs "
                    + "seulement : le paiement des bons de commande n'est pas suivi dans l'application.", true, """
            SELECT p.date_paiement AS date_constat, 'FINANCE' AS domaine, p.id_demande_mere AS cible,
                   p.id_demande_mere AS reference, concat_ws(' ', u.nom, u.prenom) AS personne,
                   concat('Payé ', p.montant_paye, ' ', COALESCE(dv.acronyme, 'MGA'), ' pour ', p.montant, ' demandé') AS detail,
                   (p.montant_paye - p.montant) * COALESCE(p.taux_change, 1) AS montant
            FROM public.paiement_direct p
                 LEFT JOIN public.devise dv ON dv.id_devise = p.id_devise
                 LEFT JOIN referentiel.utilisateur u ON u.id_utilisateur = p.id_paye_par
            WHERE p.statut = 'PAYEE' AND abs(p.montant_paye - p.montant) > 0.01
            UNION ALL
            SELECT p.date_paiement, 'FINANCE', p.id_demande_mere, p.id_demande_mere, concat_ws(' ', u.nom, u.prenom),
                   'Demande payée sans être au statut « validée »', COALESCE(p.montant_paye_ariary, d.total_estime_ariary)
            FROM public.paiement_direct p
                 JOIN public.demande_mere d ON d.id_demande_mere = p.id_demande_mere
                 LEFT JOIN referentiel.utilisateur u ON u.id_utilisateur = p.id_paye_par
            WHERE p.statut = 'PAYEE' AND d.statut <> 15
            UNION ALL
            SELECT p.date_paiement, 'FINANCE', p.id_demande_mere, p.id_demande_mere, concat_ws(' ', u.nom, u.prenom),
                   concat('Taux ', dv.acronyme, ' de ', p.taux_change, ' pour un cours enregistré de ', h.cours),
                   p.montant_paye * (p.taux_change - h.cours)
            FROM public.paiement_direct p
                 JOIN public.devise dv ON dv.id_devise = p.id_devise AND dv.acronyme <> 'MGA'
                 JOIN LATERAL (SELECT x.nouveau_cours_ariary::numeric::double precision AS cours FROM public.devise_historique x
                               WHERE x.id_devise = p.id_devise AND x.date_modification <= p.date_paiement
                               ORDER BY x.date_modification DESC LIMIT 1) h ON h.cours > 0
                 LEFT JOIN referentiel.utilisateur u ON u.id_utilisateur = p.id_paye_par
            WHERE p.statut = 'PAYEE' AND abs(p.taux_change - h.cours) > 0.02 * h.cours
            """),

    COURS_MANUEL("Cours des devises saisis à la main",
            "Cours enregistré par une personne, et non par la mise à jour automatique du matin.", true, """
            SELECT h.date_modification AS date_constat, 'DEVISE' AS domaine, NULL::text AS cible, dv.acronyme AS reference,
                   h.modifie_par AS personne,
                   concat(h.ancien_cours_ariary, ' → ', h.nouveau_cours_ariary,
                          CASE WHEN h.ancien_cours_ariary::numeric <> 0 THEN concat(' (',
                              to_char((h.nouveau_cours_ariary::numeric / h.ancien_cours_ariary::numeric - 1) * 100, 'SGFM990D00'),
                              ' %)') END) AS detail,
                   NULL::double precision AS montant
            FROM public.devise_historique h JOIN public.devise dv ON dv.id_devise = h.id_devise
            WHERE COALESCE(h.modifie_par, '') NOT LIKE 'Mise à jour automatique%'
            """),

    CUMUL_ROLES("Cumuls de rôles sensibles",
            "Compte actif qui réunit saisie et validation, plusieurs étapes du circuit, achat et paiement, "
                    + "administration et opérations, ou audit et opérations. État actuel, sans période.", false, """
            SELECT NULL::timestamp AS date_constat, 'COMPTE' AS domaine, NULL::text AS cible, u.mail AS reference,
                   concat_ws(' ', u.nom, u.prenom) AS personne,
                   concat(concat_ws(' ; ',
                       CASE WHEN r.roles @> ARRAY['MAKER', 'CHECKER'] THEN 'saisie et validation' END,
                       CASE WHEN cardinality(ARRAY(SELECT unnest(r.roles) INTERSECT
                                SELECT unnest(ARRAY['MOYENS_GENERAUX', 'CONTROLEUR', 'DFC', 'SG', 'DG']))) > 1
                            THEN 'plusieurs étapes du circuit' END,
                       CASE WHEN 'FINANCE' = ANY (r.roles) AND r.roles && ARRAY['MOYENS_GENERAUX', 'CONTROLEUR', 'DFC', 'SG', 'DG']
                            THEN 'validation et paiement' END,
                       CASE WHEN 'ADMIN' = ANY (r.roles) AND r.roles && r.operationnels THEN 'administration et opérations' END,
                       CASE WHEN 'AUDIT' = ANY (r.roles) AND (r.roles && r.operationnels OR 'ADMIN' = ANY (r.roles))
                            THEN 'audit et opérations' END),
                       ' — rôles : ', array_to_string(r.roles, ', ')) AS detail,
                   NULL::double precision AS montant
            FROM referentiel.utilisateur u
                 JOIN (SELECT ur.id_utilisateur, array_agg(trim(ro.role)::text ORDER BY ro.role) AS roles,
                              ARRAY['MOYENS_GENERAUX', 'IT', 'FINANCE', 'RH', 'CONTROLEUR', 'DFC', 'SG', 'DG', 'MAKER',
                                    'CHECKER'] AS operationnels
                       FROM public.utilisateur_role ur JOIN public.role ro ON ro.id_role = ur.id_role
                       GROUP BY ur.id_utilisateur) r ON r.id_utilisateur = u.id_utilisateur
            WHERE u.actif AND (
                  r.roles @> ARRAY['MAKER', 'CHECKER']
                  OR cardinality(ARRAY(SELECT unnest(r.roles) INTERSECT
                         SELECT unnest(ARRAY['MOYENS_GENERAUX', 'CONTROLEUR', 'DFC', 'SG', 'DG']))) > 1
                  OR ('FINANCE' = ANY (r.roles) AND r.roles && ARRAY['MOYENS_GENERAUX', 'CONTROLEUR', 'DFC', 'SG', 'DG'])
                  OR ('ADMIN' = ANY (r.roles) AND r.roles && r.operationnels)
                  OR ('AUDIT' = ANY (r.roles) AND (r.roles && r.operationnels OR 'ADMIN' = ANY (r.roles))))
            """),

    ECHECS_CONNEXION("Échecs de connexion répétés",
            "Au moins cinq échecs le même jour pour la même adresse e-mail ou, sans adresse valable, depuis le même poste.", true, """
            SELECT max(j.date_evenement) AS date_constat, 'CONNEXION' AS domaine,
                   COALESCE(j.identifiant, j.adresse_ip) AS cible, COALESCE(j.identifiant, j.adresse_ip) AS reference,
                   max(concat_ws(' ', u.nom, u.prenom)) AS personne,
                   concat(count(*), ' échecs le ', to_char(min(j.date_evenement), 'DD/MM/YYYY'), ' de ',
                          to_char(min(j.date_evenement), 'HH24:MI'), ' à ', to_char(max(j.date_evenement), 'HH24:MI'),
                          ' depuis ', string_agg(DISTINCT j.adresse_ip, ', ')) AS detail,
                   NULL::double precision AS montant
            FROM public.journal_connexion j LEFT JOIN referentiel.utilisateur u ON u.id_utilisateur = j.id_utilisateur
            WHERE j.evenement = 'ECHEC'
            GROUP BY COALESCE(j.identifiant, j.adresse_ip), j.date_evenement::date
            HAVING count(*) >= 5
            """);

    private final String libelle;
    private final String explication;
    private final boolean periode;
    private final String requete;

    ControleAudit(String libelle, String explication, boolean periode, String requete) {
        this.libelle = libelle;
        this.explication = explication;
        this.periode = periode;
        this.requete = requete;
    }

    public String getLibelle() { return libelle; }

    public String getExplication() { return explication; }

    /** Les constats sont datés et se filtrent par période ; faux pour un état actuel. */
    public boolean isPeriode() { return periode; }

    String getRequete() { return requete; }
}
