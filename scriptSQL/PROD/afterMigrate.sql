-- Joué par Flyway après chaque « migrate » (pas un script numéroté, ne pas le lancer à la main).
-- Les logins applicatifs reçoivent par défaut l'écriture sur toute table de public (script 05) :
-- on leur retire tout droit sur l'historique de Flyway.
DO $$
DECLARE
    v_login text;
BEGIN
    FOR v_login IN
        SELECT DISTINCT grantee::regrole::text
        FROM pg_class c, aclexplode(c.relacl) a
        WHERE c.oid = to_regclass('public.flyway_schema_history')
          AND a.grantee <> 0 AND a.grantee <> c.relowner
    LOOP
        EXECUTE 'REVOKE ALL ON public.flyway_schema_history FROM ' || v_login;
    END LOOP;
END $$;
