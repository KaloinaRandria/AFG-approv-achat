-- ═════════════════════════════════════════════════════════════════════════════
-- 16 — Base commune : l'appli achat passe en LECTURE SEULE sur le référentiel
--
-- Phase 4 de afg-rh/docs/plan-centralisation-referentiel.md. À exécuter EN TANT QUE postgres,
-- connecté à la base commune, AU MOMENT de déployer la version d'achat qui ne crée ni ne
-- modifie plus les utilisateurs, postes et directions (écran Organisation en consultation,
-- DemandeCompte limité aux rôles). Avant cela, l'ancienne version d'achat échouerait en
-- enregistrant un utilisateur (« permission denied for table utilisateur »).
--
-- Le login achat (<base>_app, ex. achat_approv_preprod_app) garde :
--   - la lecture de tout le référentiel ;
--   - l'écriture sur referentiel.utilisateur_validateur (valideurs du circuit d'achat, D5),
--     referentiel.demande_compte (demandes de rôles, D6) et referentiel.pdp (photos, D7 en attente).
-- Il perd l'écriture sur referentiel.utilisateur, referentiel.poste (sauf la colonne id_service :
-- rattachement d'un poste à une direction) et referentiel.service,
-- que seule l'appli afg-rh modifie (D1).
--
-- Retour arrière : GRANT INSERT, UPDATE, DELETE ON referentiel.utilisateur, referentiel.poste,
-- referentiel.service TO <login achat>;
-- Rejouable.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

DO $$
DECLARE
    v_login text := lower(current_database()) || '_app';
BEGIN
    IF to_regclass('referentiel.utilisateur') IS NULL THEN
        RAISE EXCEPTION 'referentiel.utilisateur introuvable : mauvaise base';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = v_login) THEN
        RAISE EXCEPTION 'Login achat % introuvable', v_login;
    END IF;

    EXECUTE format('REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON referentiel.utilisateur, '
                || 'referentiel.poste, referentiel.service FROM %I', v_login);
    -- Exception : le rattachement d'un poste à une direction reste géré dans achat
    -- (écran Directions et postes, onglet Postes) ; afg-rh ne gère pas cette colonne.
    EXECUTE format('GRANT UPDATE (id_service) ON referentiel.poste TO %I', v_login);
    -- Tables créées plus tard dans referentiel : lecture seule par défaut pour achat
    EXECUTE format('ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA referentiel '
                || 'REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLES FROM %I', v_login);
END $$;

COMMIT;

-- Contrôle : droits du login achat sur le référentiel
-- (attendu : utilisateur, service = SELECT, REFERENCES seulement ; poste : + UPDATE sur id_service,
--  visible dans information_schema.column_privileges)
SELECT table_name, string_agg(privilege_type, ', ' ORDER BY privilege_type) AS droits
FROM information_schema.role_table_grants
WHERE grantee = lower(current_database()) || '_app' AND table_schema = 'referentiel'
GROUP BY table_name ORDER BY 1;
