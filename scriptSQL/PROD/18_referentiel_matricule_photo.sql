-- ═════════════════════════════════════════════════════════════════════════════
-- 18 — Décision D7 : matricule et photo des collaborateurs partagés dans le référentiel
--
-- afg-rh/docs/plan-centralisation-referentiel.md, D7 (validée le 02/12/2026). À exécuter EN TANT
-- QUE postgres, connecté à la base commune, après 15_reprise_referentiel.sql, AVANT de déployer
-- la version d'afg-rh qui mappe referentiel.utilisateur.matricule (sinon elle refuse de démarrer :
-- « missing column [matricule] »). Sans effet sur achat et process (colonne en plus).
--
--   1. referentiel.utilisateur.matricule (nullable : stagiaires sans matricule), unique quand
--      il est renseigné. S'arrête, sans rien appliquer, si deux collaborateurs reliés au
--      référentiel ont le même matricule (la liste est affichée : à corriger dans afg-rh).
--   2. Reprise : matricule (sans espaces autour, vide = null) et miniature de la photo
--      (rh.pdp.thumbnail, base64) des collaborateurs reliés. Seule la miniature est partagée :
--      le chemin de l'original n'a de sens que sur le serveur d'afg-rh. rh.pdp reste la source ;
--      afg-rh recopie ensuite à chaque enregistrement (ReferentielService).
--   3. Droits : la photo est gérée par afg-rh ; le login achat (<base>_app) passe en lecture
--      seule sur referentiel.pdp. Le login afg-rh (rh_<env>_app) y écrit déjà (script 14).
--
-- Rejouable : la colonne et l'index ne sont créés qu'une fois ; la reprise réaligne les valeurs.
-- Retour arrière : DROP INDEX referentiel.uk_utilisateur_matricule;
--   ALTER TABLE referentiel.utilisateur DROP COLUMN matricule;
--   UPDATE referentiel.utilisateur SET id_pdp = NULL; DELETE FROM referentiel.pdp;
--   GRANT INSERT, UPDATE, DELETE ON referentiel.pdp TO <login achat>;
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

DO $$
DECLARE
    v_liste text;
BEGIN
    IF to_regclass('rh.collaborateur') IS NULL OR to_regclass('referentiel.utilisateur') IS NULL THEN
        RAISE EXCEPTION 'rh.collaborateur ou referentiel.utilisateur introuvable : mauvaise base, ou scripts 13 à 15 non exécutés';
    END IF;

    SELECT string_agg(format('%s (collaborateurs %s)', m, ids), '; ')
    INTO v_liste
    FROM (SELECT btrim(matricule) AS m, string_agg(id::text, ', ' ORDER BY id) AS ids
          FROM rh.collaborateur
          WHERE id_utilisateur IS NOT NULL AND btrim(coalesce(matricule, '')) <> ''
          GROUP BY 1 HAVING count(*) > 1) d;
    IF v_liste IS NOT NULL THEN
        RAISE EXCEPTION 'Matricules en double à corriger dans afg-rh avant ce script : %', v_liste;
    END IF;
END $$;

-- ── 1. Matricule ────────────────────────────────────────────────────────────
ALTER TABLE referentiel.utilisateur ADD COLUMN IF NOT EXISTS matricule varchar(50);
COMMENT ON COLUMN referentiel.utilisateur.matricule IS
    'Matricule RH (afg-rh, décision D7) ; null si non renseigné (stagiaires)';

UPDATE referentiel.utilisateur u
SET matricule = nullif(btrim(c.matricule), '')
FROM rh.collaborateur c
WHERE c.id_utilisateur = u.id_utilisateur
  AND u.matricule IS DISTINCT FROM nullif(btrim(c.matricule), '');

CREATE UNIQUE INDEX IF NOT EXISTS uk_utilisateur_matricule
    ON referentiel.utilisateur (matricule) WHERE matricule IS NOT NULL;

-- ── 2. Photo (miniature) ────────────────────────────────────────────────────
-- Utilisateurs qui ont déjà une photo dans le référentiel : miniature réalignée sur RH
UPDATE referentiel.pdp p
SET thumbnail = rp.thumbnail
FROM referentiel.utilisateur u
JOIN rh.collaborateur c ON c.id_utilisateur = u.id_utilisateur
JOIN rh.pdp rp ON rp.id = c.id_pdp
WHERE p.id_pdp = u.id_pdp
  AND btrim(coalesce(rp.thumbnail, '')) <> ''
  AND p.thumbnail IS DISTINCT FROM rp.thumbnail;

-- Les autres : une ligne referentiel.pdp par utilisateur
DO $$
DECLARE
    r record;
    v_id integer;
    v_nb integer := 0;
BEGIN
    FOR r IN
        SELECT u.id_utilisateur, rp.thumbnail
        FROM referentiel.utilisateur u
        JOIN rh.collaborateur c ON c.id_utilisateur = u.id_utilisateur
        JOIN rh.pdp rp ON rp.id = c.id_pdp
        WHERE u.id_pdp IS NULL AND btrim(coalesce(rp.thumbnail, '')) <> ''
    LOOP
        INSERT INTO referentiel.pdp (thumbnail, original) VALUES (r.thumbnail, NULL) RETURNING id_pdp INTO v_id;
        UPDATE referentiel.utilisateur SET id_pdp = v_id WHERE id_utilisateur = r.id_utilisateur;
        v_nb := v_nb + 1;
    END LOOP;
    RAISE NOTICE '% photo(s) ajoutée(s) au référentiel', v_nb;
END $$;

-- ── 3. Droits : achat en lecture seule sur referentiel.pdp ──────────────────
DO $$
DECLARE
    v_login text := lower(current_database()) || '_app';
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = v_login) THEN
        EXECUTE format('REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON referentiel.pdp FROM %I', v_login);
    ELSE
        RAISE NOTICE 'Login achat % absent : droits inchangés', v_login;
    END IF;
END $$;

COMMIT;

-- ── Contrôles ───────────────────────────────────────────────────────────────
-- 1. Synthèse (attendu sur la base de dev au 02/12/2026 : ~150 matricules, ~78 photos)
SELECT
    (SELECT count(*) FROM referentiel.utilisateur WHERE matricule IS NOT NULL)                      AS utilisateurs_avec_matricule,
    (SELECT count(*) FROM referentiel.utilisateur WHERE id_pdp IS NOT NULL)                         AS utilisateurs_avec_photo,
    (SELECT count(*) FROM rh.collaborateur c WHERE c.id_utilisateur IS NOT NULL
        AND btrim(coalesce(c.matricule, '')) = '')                                                  AS relies_sans_matricule;

-- 2. Matricules qui ne ressemblent pas à un matricule (à corriger dans afg-rh)
SELECT c.id, c.nom, c.prenom, c.matricule FROM rh.collaborateur c
WHERE btrim(coalesce(c.matricule, '')) <> '' AND btrim(c.matricule) !~ '^[A-Za-z]{0,3}[0-9]+$'
ORDER BY c.nom;

-- 3. Droits du login achat sur referentiel.pdp (attendu : SELECT, REFERENCES)
SELECT grantee, string_agg(privilege_type, ', ' ORDER BY privilege_type) AS droits
FROM information_schema.role_table_grants
WHERE table_schema = 'referentiel' AND table_name = 'pdp' AND grantee LIKE '%\_app' ESCAPE '\'
GROUP BY grantee ORDER BY grantee;
