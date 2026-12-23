-- ═════════════════════════════════════════════════════════════════════════════
-- 25 — Identifiant de mission préfixé (MS00000001)
--
-- Comme les demandes (DM…), bons de commande (BC…) et bons de livraison (BL…), l'identifiant
-- d'une mission devient une chaîne : préfixe « MS » + numéro sur 8 chiffres, tiré de la séquence
-- existante mission_id_mission_seq (créée par le SERIAL du script 10) par l'application
-- (IdGenerator) : la colonne n'a plus de valeur par défaut.
--
--   mission.id_mission              INTEGER -> VARCHAR(20), reprise : 12 -> MS00000012
--   validation_mission.id_mission   idem (clé étrangère recréée, ON DELETE CASCADE)
--   paiement_mission.id_mission     idem (clé étrangère recréée, ON DELETE CASCADE)
--
-- Les liens déjà envoyés par mail (/mission/12) ne fonctionnent plus après la reprise.
-- À exécuter AVANT de déployer la version d'achat qui mappe l'identifiant en chaîne. Sans effet
-- sur afg-rh et AFG-process. Rejouable : ne fait rien si la colonne est déjà une chaîne.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

DO $$
DECLARE
    fk RECORD;
BEGIN
    IF (SELECT data_type FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'mission' AND column_name = 'id_mission') <> 'integer' THEN
        RAISE NOTICE 'mission.id_mission est déjà une chaîne : rien à faire.';
        RETURN;
    END IF;

    -- Clés étrangères vers mission (noms variables selon les bases)
    FOR fk IN
        SELECT c.conrelid::regclass AS table_fille, c.conname
        FROM pg_constraint c
        WHERE c.contype = 'f' AND c.confrelid = 'public.mission'::regclass
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.table_fille, fk.conname);
    END LOOP;

    ALTER TABLE public.mission ALTER COLUMN id_mission DROP DEFAULT;
    ALTER TABLE public.mission ALTER COLUMN id_mission TYPE VARCHAR(20)
        USING 'MS' || lpad(id_mission::text, 8, '0');

    ALTER TABLE public.validation_mission ALTER COLUMN id_mission TYPE VARCHAR(20)
        USING 'MS' || lpad(id_mission::text, 8, '0');
    ALTER TABLE public.paiement_mission ALTER COLUMN id_mission TYPE VARCHAR(20)
        USING 'MS' || lpad(id_mission::text, 8, '0');

    ALTER TABLE public.validation_mission ADD CONSTRAINT validation_mission_id_mission_fkey
        FOREIGN KEY (id_mission) REFERENCES public.mission (id_mission) ON DELETE CASCADE;
    ALTER TABLE public.paiement_mission ADD CONSTRAINT paiement_mission_id_mission_fkey
        FOREIGN KEY (id_mission) REFERENCES public.mission (id_mission) ON DELETE CASCADE;
END $$;

COMMENT ON COLUMN public.mission.id_mission IS
    'Identifiant MS + 8 chiffres, numéro tiré de mission_id_mission_seq par l''application';

-- Contrôles
SELECT data_type, character_maximum_length, column_default
FROM information_schema.columns
WHERE table_schema = 'public' AND table_name = 'mission' AND column_name = 'id_mission';

SELECT (SELECT count(*) FROM public.mission)                                   AS missions,
       (SELECT count(*) FROM public.mission WHERE id_mission NOT LIKE 'MS%')   AS sans_prefixe,
       (SELECT last_value FROM public.mission_id_mission_seq)                  AS derniere_valeur_sequence;

COMMIT;
