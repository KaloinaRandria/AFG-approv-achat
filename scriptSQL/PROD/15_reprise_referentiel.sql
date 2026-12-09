-- ═════════════════════════════════════════════════════════════════════════════
-- 15 — Reprise : afg-rh devient la source du référentiel (directions, postes, utilisateurs)
--
-- Phase 2 de afg-rh/docs/plan-centralisation-referentiel.md. À exécuter EN TANT QUE postgres,
-- connecté à la base commune, après le script 14, applis arrêtées. Une seule transaction :
-- en cas d'erreur, rien n'est appliqué. À exécuter UNE fois (s'arrête s'il l'a déjà été).
--
-- Règles (décisions validées le 01/12/2026) :
--   D3  RH fait foi : nom, prénom, actif, poste, direction, contact et supérieur (= N+1 RH)
--       des utilisateurs rapprochés sont écrasés par les valeurs RH. Un collaborateur inactif
--       dans RH devient inactif dans le référentiel : il perd l'accès à achat et process.
--   D2  rh.collaborateur.id_utilisateur relie chaque collaborateur à son utilisateur.
--   D10 pas d'utilisateur sans mail : les collaborateurs sans mail (ou au mail fictif
--       « nonapplicable@… ») ne sont pas créés ; ils le seront quand le mail sera saisi.
--   D9  les comptes du référentiel absents d'afg-rh ne sont pas touchés ; ils sont listés
--       (ils devaient être créés dans afg-rh avant la reprise).
--   D4  directions : rapprochées par acronyme (rh.direction.metier = service.acronyme), sinon
--       par libellé ; postes : par libellé (casse, accents et espaces ignorés), les postes RH
--       en double donnent un seul poste du référentiel ; les manquants sont créés.
--
-- Ensuite, les clés étrangères RH vers rh.direction / rh.poste (collaborateur, contrat,
-- matrice_flexcube…) sont reportées sur referentiel.service / referentiel.poste, et
-- rh.direction / rh.poste sont renommées migr_ancienne_direction / migr_ancienne_poste
-- (gardées pour un éventuel retour arrière).
--
-- Arrêts bloquants (rien n'est fait) : mail RH invalide (accent, espace…), même mail sur
-- deux collaborateurs, même mail sur deux utilisateurs du référentiel, service du référentiel
-- choisi pour deux directions RH.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

-- ── Outils (fonctions temporaires, disparaissent à la fin de la session) ────
CREATE FUNCTION pg_temp.norm(s text) RETURNS text LANGUAGE sql IMMUTABLE AS $f$
    SELECT btrim(regexp_replace(
               translate(lower(coalesce(s, '')), 'àâäáãåçéèêëíìîïñóòôöõúùûüýÿ', 'aaaaaaceeeeiiiinooooouuuuyy'),
               '[^a-z0-9]+', ' ', 'g'))
$f$;

-- Mail RH utilisable comme clé, ou null (vide, fictif)
CREATE FUNCTION pg_temp.mail_rh(s text) RETURNS text LANGUAGE sql IMMUTABLE AS $f$
    SELECT CASE WHEN s IS NULL OR btrim(s) = '' OR lower(btrim(s)) LIKE 'nonapplicable@%' THEN NULL
                ELSE lower(btrim(s)) END
$f$;

CREATE FUNCTION pg_temp.espaces(s text) RETURNS text LANGUAGE sql IMMUTABLE AS $f$
    SELECT nullif(btrim(regexp_replace(s, '\s+', ' ', 'g')), '')
$f$;

-- ── Contrôles préalables ────────────────────────────────────────────────────
DO $$
DECLARE
    v_liste text;
BEGIN
    IF to_regclass('rh.migr_correspondance_poste') IS NULL THEN
        RAISE EXCEPTION 'Exécuter d''abord le script 14 (14_schema_rh_droits.sql)';
    END IF;
    IF to_regclass('rh.migr_ancienne_direction') IS NOT NULL OR to_regclass('rh.direction') IS NULL THEN
        RAISE EXCEPTION 'Reprise déjà exécutée sur cette base (rh.direction a déjà été renommée)';
    END IF;

    SELECT string_agg(id || ' : ' || email, ', ') INTO v_liste
    FROM rh.collaborateur
    WHERE pg_temp.mail_rh(email) IS NOT NULL
      AND pg_temp.mail_rh(email) !~ '^[a-z0-9._%+''-]+@[a-z0-9.-]+\.[a-z]{2,}$';
    IF v_liste IS NOT NULL THEN
        RAISE EXCEPTION 'Mails RH invalides (à corriger dans afg-rh) : %', v_liste;
    END IF;

    SELECT string_agg(m, ', ') INTO v_liste FROM (
        SELECT pg_temp.mail_rh(email) AS m FROM rh.collaborateur
        WHERE pg_temp.mail_rh(email) IS NOT NULL GROUP BY 1 HAVING count(*) > 1) d;
    IF v_liste IS NOT NULL THEN
        RAISE EXCEPTION 'Mails portés par plusieurs collaborateurs RH : %', v_liste;
    END IF;

    SELECT string_agg(m, ', ') INTO v_liste FROM (
        SELECT lower(btrim(mail)) AS m FROM referentiel.utilisateur
        WHERE nullif(btrim(mail), '') IS NOT NULL GROUP BY 1 HAVING count(*) > 1) d;
    IF v_liste IS NOT NULL THEN
        RAISE EXCEPTION 'Mails portés par plusieurs utilisateurs du référentiel : %', v_liste;
    END IF;
END $$;

-- ── 1. Directions → referentiel.service ─────────────────────────────────────
INSERT INTO rh.migr_correspondance_direction (id_direction_rh, id_service, methode)
SELECT d.id, s.id_service, 'acronyme'
FROM rh.direction d
CROSS JOIN LATERAL (
    SELECT s.id_service FROM referentiel.service s
    WHERE upper(btrim(s.acronyme)) = upper(btrim(d.metier)) AND btrim(d.metier) <> ''
    ORDER BY s.id_service LIMIT 1) s;

INSERT INTO rh.migr_correspondance_direction (id_direction_rh, id_service, methode)
SELECT d.id, s.id_service, 'libellé'
FROM rh.direction d
CROSS JOIN LATERAL (
    SELECT s.id_service FROM referentiel.service s
    WHERE pg_temp.norm(s.libelle) = pg_temp.norm(d.libelle)
    ORDER BY s.id_service LIMIT 1) s
WHERE NOT EXISTS (SELECT 1 FROM rh.migr_correspondance_direction m WHERE m.id_direction_rh = d.id);

DO $$
DECLARE
    d record;
    v_id integer;
BEGIN
    FOR d IN SELECT * FROM rh.direction x
             WHERE NOT EXISTS (SELECT 1 FROM rh.migr_correspondance_direction m WHERE m.id_direction_rh = x.id)
    LOOP
        INSERT INTO referentiel.service (libelle, acronyme, actif)
        VALUES (pg_temp.espaces(d.libelle), nullif(upper(btrim(d.metier)), ''), true)
        RETURNING id_service INTO v_id;
        INSERT INTO rh.migr_correspondance_direction VALUES (d.id, v_id, 'créée');
        RAISE NOTICE 'Direction créée dans le référentiel : % (%)', d.libelle, d.metier;
    END LOOP;

    IF EXISTS (SELECT 1 FROM rh.migr_correspondance_direction GROUP BY id_service HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'Un service du référentiel correspond à plusieurs directions RH : voir rh.migr_correspondance_direction';
    END IF;
END $$;

-- RH fait foi : libellé et acronyme
UPDATE referentiel.service s
SET libelle  = pg_temp.espaces(d.libelle),
    acronyme = coalesce(nullif(upper(btrim(d.metier)), ''), s.acronyme)
FROM rh.migr_correspondance_direction m
JOIN rh.direction d ON d.id = m.id_direction_rh
WHERE s.id_service = m.id_service
  AND (s.libelle IS DISTINCT FROM pg_temp.espaces(d.libelle)
       OR s.acronyme IS DISTINCT FROM coalesce(nullif(upper(btrim(d.metier)), ''), s.acronyme));

-- ── 2. Postes → referentiel.poste ───────────────────────────────────────────
-- Postes RH absents du référentiel : un seul poste créé par libellé (les doublons RH
-- sont regroupés), rattaché à la direction la plus fréquente de ses titulaires.
DO $$
DECLARE
    p record;
    v_id integer;
BEGIN
    FOR p IN
        SELECT DISTINCT ON (pg_temp.norm(x.libelle))
               pg_temp.norm(x.libelle) AS cle, pg_temp.espaces(x.libelle) AS libelle, x.categorie
        FROM rh.poste x
        WHERE pg_temp.norm(x.libelle) <> ''
          AND NOT EXISTS (SELECT 1 FROM referentiel.poste r WHERE pg_temp.norm(r.poste) = pg_temp.norm(x.libelle))
        ORDER BY pg_temp.norm(x.libelle), x.id
    LOOP
        INSERT INTO referentiel.poste (poste, categorie, id_service)
        VALUES (p.libelle, p.categorie, (
            SELECT m.id_service
            FROM rh.collaborateur c
            JOIN rh.poste x ON x.id = c.id_poste
            JOIN rh.migr_correspondance_direction m ON m.id_direction_rh = c.direction_id
            WHERE pg_temp.norm(x.libelle) = p.cle
            GROUP BY m.id_service ORDER BY count(*) DESC, m.id_service LIMIT 1))
        RETURNING id_poste INTO v_id;
        RAISE NOTICE 'Poste créé dans le référentiel : %', p.libelle;
    END LOOP;
END $$;

INSERT INTO rh.migr_correspondance_poste (id_poste_rh, id_poste, methode)
SELECT x.id, r.id_poste, 'libellé'
FROM rh.poste x
CROSS JOIN LATERAL (
    SELECT r.id_poste FROM referentiel.poste r
    WHERE pg_temp.norm(r.poste) = pg_temp.norm(x.libelle)
    ORDER BY r.id_poste LIMIT 1) r;

DO $$
DECLARE
    v_liste text;
BEGIN
    SELECT string_agg(x.id || ' « ' || coalesce(x.libelle, '') || ' »', ', ') INTO v_liste
    FROM rh.poste x
    WHERE NOT EXISTS (SELECT 1 FROM rh.migr_correspondance_poste m WHERE m.id_poste_rh = x.id);
    IF v_liste IS NOT NULL THEN
        RAISE EXCEPTION 'Postes RH sans correspondance (libellé vide ?) : %', v_liste;
    END IF;
END $$;

-- Catégorie RH sur les postes du référentiel qui n'en ont pas
UPDATE referentiel.poste r
SET categorie = x.categorie
FROM rh.migr_correspondance_poste m
JOIN rh.poste x ON x.id = m.id_poste_rh
WHERE r.id_poste = m.id_poste AND r.categorie IS NULL AND x.categorie IS NOT NULL;

-- ── 3. Utilisateurs ─────────────────────────────────────────────────────────
-- 3a. Rapprochement par mail
UPDATE rh.collaborateur c
SET id_utilisateur = u.id_utilisateur
FROM referentiel.utilisateur u
WHERE lower(btrim(u.mail)) = pg_temp.mail_rh(c.email)
  AND c.id_utilisateur IS NULL;

-- 3b. Collaborateurs actifs, avec un mail, absents du référentiel : création (D10)
INSERT INTO referentiel.utilisateur (nom, prenom, mail, contact, actif, id_poste, id_service)
SELECT pg_temp.espaces(c.nom), pg_temp.espaces(c.prenom), pg_temp.mail_rh(c.email),
       pg_temp.espaces(c.contact), true, mp.id_poste, md.id_service
FROM rh.collaborateur c
LEFT JOIN rh.migr_correspondance_poste mp ON mp.id_poste_rh = c.id_poste
LEFT JOIN rh.migr_correspondance_direction md ON md.id_direction_rh = c.direction_id
WHERE c.id_utilisateur IS NULL
  AND coalesce(c.is_actif, true)
  AND pg_temp.mail_rh(c.email) IS NOT NULL;

UPDATE rh.collaborateur c
SET id_utilisateur = u.id_utilisateur
FROM referentiel.utilisateur u
WHERE lower(btrim(u.mail)) = pg_temp.mail_rh(c.email)
  AND c.id_utilisateur IS NULL;

-- 3c. RH fait foi (D3) : identité, statut, poste, direction, contact
UPDATE referentiel.utilisateur u
SET nom        = coalesce(pg_temp.espaces(c.nom), u.nom),
    prenom     = coalesce(pg_temp.espaces(c.prenom), u.prenom),
    actif      = coalesce(c.is_actif, true),
    id_poste   = coalesce(mp.id_poste, u.id_poste),
    id_service = coalesce(md.id_service, u.id_service),
    contact    = coalesce(pg_temp.espaces(c.contact), u.contact)
FROM rh.collaborateur c
LEFT JOIN rh.migr_correspondance_poste mp ON mp.id_poste_rh = c.id_poste
LEFT JOIN rh.migr_correspondance_direction md ON md.id_direction_rh = c.direction_id
WHERE u.id_utilisateur = c.id_utilisateur;

-- 3d. Supérieur = utilisateur du N+1 RH (D3, D5). Un N+1 égal au collaborateur lui-même
--     (convention du haut de l'organigramme) donne un supérieur vide. Si le N+1 n'a pas
--     d'utilisateur (pas de mail), le supérieur actuel est conservé.
UPDATE referentiel.utilisateur u
SET id_superieur = CASE WHEN n1.id_utilisateur = c.id_utilisateur THEN NULL ELSE n1.id_utilisateur END
FROM rh.collaborateur c
JOIN rh.collaborateur n1 ON n1.id = c.id_n1
WHERE u.id_utilisateur = c.id_utilisateur
  AND n1.id_utilisateur IS NOT NULL
  AND u.id_superieur IS DISTINCT FROM
      (CASE WHEN n1.id_utilisateur = c.id_utilisateur THEN NULL ELSE n1.id_utilisateur END);

-- ── 4. Clés étrangères RH : direction → referentiel.service, poste → referentiel.poste ──
DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT con.conname, con.conrelid::regclass AS tbl, att.attname AS col,
               CASE WHEN con.confrelid = 'rh.direction'::regclass::oid THEN 'direction' ELSE 'poste' END AS cible
        FROM pg_constraint con
        JOIN pg_attribute att ON att.attrelid = con.conrelid AND att.attnum = con.conkey[1]
        WHERE con.contype = 'f'
          AND cardinality(con.conkey) = 1
          AND con.confrelid IN ('rh.direction'::regclass::oid, 'rh.poste'::regclass::oid)
    LOOP
        IF fk.cible = 'direction' THEN
            EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.tbl, fk.conname);
            EXECUTE format('UPDATE %s t SET %I = m.id_service FROM rh.migr_correspondance_direction m '
                        || 'WHERE t.%I = m.id_direction_rh', fk.tbl, fk.col, fk.col);
            EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I FOREIGN KEY (%I) '
                        || 'REFERENCES referentiel.service (id_service)', fk.tbl, fk.conname, fk.col);
        ELSE
            EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.tbl, fk.conname);
            EXECUTE format('UPDATE %s t SET %I = m.id_poste FROM rh.migr_correspondance_poste m '
                        || 'WHERE t.%I = m.id_poste_rh', fk.tbl, fk.col, fk.col);
            EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I FOREIGN KEY (%I) '
                        || 'REFERENCES referentiel.poste (id_poste)', fk.tbl, fk.conname, fk.col);
        END IF;
        RAISE NOTICE 'FK % de % (%) reportée sur le référentiel (%)', fk.conname, fk.tbl, fk.col, fk.cible;
    END LOOP;
END $$;

ALTER TABLE rh.direction RENAME TO migr_ancienne_direction;
ALTER TABLE rh.poste RENAME TO migr_ancienne_poste;

COMMIT;

-- ── Contrôles ───────────────────────────────────────────────────────────────
-- 1. Synthèse
SELECT
    (SELECT count(*) FROM rh.migr_correspondance_direction)                                   AS directions_rh,
    (SELECT count(*) FROM rh.migr_correspondance_direction WHERE methode = 'créée')           AS services_crees,
    (SELECT count(*) FROM rh.migr_correspondance_poste)                                       AS postes_rh,
    (SELECT count(DISTINCT id_poste) FROM rh.migr_correspondance_poste)                       AS postes_referentiel,
    (SELECT count(*) FROM rh.collaborateur WHERE id_utilisateur IS NOT NULL)                  AS collaborateurs_relies,
    (SELECT count(*) FROM rh.collaborateur WHERE id_utilisateur IS NULL AND coalesce(is_actif, true)) AS actifs_sans_utilisateur;

-- 2. Collaborateurs actifs sans utilisateur (attendu : seulement ceux sans mail, D10)
SELECT id, nom, prenom, email FROM rh.collaborateur
WHERE id_utilisateur IS NULL AND coalesce(is_actif, true) ORDER BY nom;

-- 3. Utilisateurs actifs du référentiel sans collaborateur RH (D9 : attendu aucune ligne
--    si les stagiaires ont été créés dans afg-rh avant la reprise)
SELECT u.id_utilisateur, u.nom, u.prenom, u.mail FROM referentiel.utilisateur u
WHERE u.actif AND NOT EXISTS (SELECT 1 FROM rh.collaborateur c WHERE c.id_utilisateur = u.id_utilisateur)
ORDER BY u.nom;

-- 4. Clés étrangères RH vers le référentiel (attendu : collaborateur, contrat, matrice_flexcube…)
SELECT conrelid::regclass AS table_rh, conname, pg_get_constraintdef(oid) AS definition
FROM pg_constraint
WHERE contype = 'f' AND connamespace = 'rh'::regnamespace
  AND confrelid IN ('referentiel.service'::regclass, 'referentiel.poste'::regclass, 'referentiel.utilisateur'::regclass)
ORDER BY 1;
