-- ═════════════════════════════════════════════════════════════════════════════
-- 13 — Préparation de l'export d'afg-rh : le schéma public d'une COPIE de la base RH
--     devient le schéma "rh"
--
-- Phase 2 de afg-rh/docs/plan-centralisation-referentiel.md. À exécuter EN TANT QUE postgres,
-- connecté à une COPIE de la base RH, jamais à la base RH elle-même :
--   CREATE DATABASE "RH_MIGR" TEMPLATE "RH_PREPROD2";   (connecté à la base postgres,
--   sans session ouverte sur RH_PREPROD2 : appli arrêtée, onglets pgAdmin fermés)
--
-- Ensuite (voir README.md de ce dossier) : pg_dump du seul schéma rh de cette copie,
-- puis restauration dans la base commune (ACHAT_APPROV_MIGR, puis _PREPROD, puis _PROD).
--
-- Retire aussi l'extension postgres_fdw et le serveur distant rh_server (vers la base "RH"),
-- présents dans RH_PREPROD2 sans aucune table distante : reliquat d'un import, inutile
-- dans la base commune.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

DO $$
BEGIN
    IF current_database() !~* '(migr|copie|export)' THEN
        RAISE EXCEPTION 'Base "%" : ce script ne s''exécute que sur une COPIE de la base RH '
                        '(nom contenant MIGR, COPIE ou EXPORT).', current_database();
    END IF;
    IF to_regclass('public.collaborateur') IS NULL THEN
        RAISE EXCEPTION 'public.collaborateur introuvable : déjà exécuté, ou mauvaise base ?';
    END IF;
END $$;

DROP SERVER IF EXISTS rh_server CASCADE;
DROP EXTENSION IF EXISTS postgres_fdw;

ALTER SCHEMA public RENAME TO rh;
CREATE SCHEMA public AUTHORIZATION postgres;
COMMENT ON SCHEMA rh IS 'Tables de l''appli afg-rh. Utilisateurs, postes, directions : schéma referentiel.';

COMMIT;

-- Contrôle : nombre de tables et de séquences du schéma rh (RH_PREPROD2 au 01/12/2026 : 95 tables)
SELECT
    (SELECT count(*) FROM information_schema.tables WHERE table_schema = 'rh' AND table_type = 'BASE TABLE') AS tables_rh,
    (SELECT count(*) FROM information_schema.sequences WHERE sequence_schema = 'rh')                         AS sequences_rh,
    (SELECT count(*) FROM rh.collaborateur)                                                                 AS collaborateurs;
