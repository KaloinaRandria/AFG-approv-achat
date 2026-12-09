-- ═════════════════════════════════════════════════════════════════════════════
-- 14 — Base commune : login de l'appli afg-rh, droits, colonnes ajoutées au référentiel
--
-- Phase 2 de afg-rh/docs/plan-centralisation-referentiel.md. À exécuter EN TANT QUE postgres,
-- connecté à la base commune (ACHAT_APPROV_MIGR pour la répétition, puis
-- ACHAT_APPROV_PREPROD, puis ACHAT_APPROV_PROD), APRÈS la restauration du schéma rh
-- (script 13 + pg_dump / restauration, voir README.md de ce dossier).
--
-- Ne touche à aucune donnée existante :
--   - referentiel.poste.categorie (catégorie de poste RH : FRONTOFFICE, BACKOFFICE, SUPPORT) ;
--   - rh.collaborateur.id_utilisateur : lien vers referentiel.utilisateur (décision D2) ;
--   - tables de correspondance rh.migr_correspondance_direction / _poste (remplies par le script 15) ;
--   - login rh_<environnement>_app (rh_preprod_app, rh_prod_app, rh_migr_app…), créé sans mot
--     de passe s'il n'existe pas : le définir ensuite avec ALTER ROLE … PASSWORD '…';
--     Droits : lecture / écriture sur rh ET sur referentiel (afg-rh en est propriétaire, D1),
--     rien sur public (achat) ni process.
--
-- Les logins achat et process n'ont aucun droit sur rh (aucun GRANT : données sensibles).
-- Rejouable.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

DO $$
BEGIN
    IF to_regclass('referentiel.utilisateur') IS NULL THEN
        RAISE EXCEPTION 'referentiel.utilisateur introuvable : mauvaise base (attendu : base commune ACHAT_APPROV_xxx)';
    END IF;
    IF to_regclass('rh.collaborateur') IS NULL THEN
        RAISE EXCEPTION 'rh.collaborateur introuvable : restaurer d''abord le schéma rh (script 13 + pg_dump, voir README)';
    END IF;
END $$;

-- ── Colonnes ────────────────────────────────────────────────────────────────
ALTER TABLE referentiel.poste ADD COLUMN IF NOT EXISTS categorie varchar(50);
COMMENT ON COLUMN referentiel.poste.categorie IS 'Catégorie de poste (afg-rh) : FRONTOFFICE, BACKOFFICE, SUPPORT';

ALTER TABLE rh.collaborateur ADD COLUMN IF NOT EXISTS id_utilisateur integer;
COMMENT ON COLUMN rh.collaborateur.id_utilisateur IS
    'Utilisateur du référentiel commun (null si le collaborateur n''a pas de mail, décision D10)';

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_collaborateur_utilisateur') THEN
        ALTER TABLE rh.collaborateur ADD CONSTRAINT fk_collaborateur_utilisateur
            FOREIGN KEY (id_utilisateur) REFERENCES referentiel.utilisateur (id_utilisateur);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'uk_collaborateur_utilisateur') THEN
        ALTER TABLE rh.collaborateur ADD CONSTRAINT uk_collaborateur_utilisateur UNIQUE (id_utilisateur);
    END IF;
END $$;

-- ── Correspondances (traçabilité de la reprise, script 15) ───────────────────
CREATE TABLE IF NOT EXISTS rh.migr_correspondance_direction (
    id_direction_rh integer PRIMARY KEY,
    id_service      integer NOT NULL REFERENCES referentiel.service (id_service),
    methode         varchar(30) NOT NULL
);
CREATE TABLE IF NOT EXISTS rh.migr_correspondance_poste (
    id_poste_rh integer PRIMARY KEY,
    id_poste    integer NOT NULL REFERENCES referentiel.poste (id_poste),
    methode     varchar(30) NOT NULL
);

-- ── Login de l'appli afg-rh et droits ───────────────────────────────────────
DO $$
DECLARE
    v_base  text := current_database();
    v_login text := replace(lower(current_database()), 'achat_approv', 'rh') || '_app';
    v_schema text;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = v_login) THEN
        EXECUTE format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION', v_login);
        RAISE NOTICE 'Login % créé : définir son mot de passe avec ALTER ROLE % PASSWORD ''…'';', v_login, v_login;
    END IF;

    EXECUTE format('GRANT CONNECT, TEMPORARY ON DATABASE %I TO %I', v_base, v_login);

    -- rh et referentiel : lecture / écriture des données (aucun droit de modifier le schéma)
    FOREACH v_schema IN ARRAY ARRAY['rh', 'referentiel'] LOOP
        EXECUTE format('GRANT USAGE ON SCHEMA %I TO %I', v_schema, v_login);
        EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE, REFERENCES ON ALL TABLES IN SCHEMA %I TO %I', v_schema, v_login);
        EXECUTE format('GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA %I TO %I', v_schema, v_login);
        EXECUTE format('ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA %I '
                    || 'GRANT SELECT, INSERT, UPDATE, DELETE, REFERENCES ON TABLES TO %I', v_schema, v_login);
        EXECUTE format('ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA %I '
                    || 'GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO %I', v_schema, v_login);
    END LOOP;

    -- Noms sans préfixe : d'abord rh (ex. rh.pdp, rh.role), puis referentiel
    EXECUTE format('ALTER ROLE %I IN DATABASE %I SET search_path = rh, referentiel', v_login, current_database());
END $$;

COMMIT;

-- ── Contrôles ───────────────────────────────────────────────────────────────
-- 1. Droits du login afg-rh par schéma (attendu : rh et referentiel, rien sur public ni process)
SELECT table_schema, count(DISTINCT table_name) AS tables, string_agg(DISTINCT privilege_type, ', ') AS droits
FROM information_schema.role_table_grants
WHERE grantee = replace(lower(current_database()), 'achat_approv', 'rh') || '_app'
GROUP BY table_schema ORDER BY 1;

-- 2. Aucun droit des logins achat / process sur rh (attendu : aucune ligne)
SELECT grantee, count(*) FROM information_schema.role_table_grants
WHERE table_schema = 'rh' AND grantee <> 'postgres'
  AND grantee <> replace(lower(current_database()), 'achat_approv', 'rh') || '_app'
GROUP BY grantee;
