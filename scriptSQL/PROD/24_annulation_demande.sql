-- ═════════════════════════════════════════════════════════════════════════════
-- 24 — Annulation d'une demande validée
--
-- Une demande validée que rien n'engage encore (ni bon de commande, ni sortie de stock, ni
-- transmission à la Finance) peut être annulée par le valideur des Moyens Généraux : statut -2
-- (StatutDemande.ANNULEE), distinct du refus (-1).
--
--   demande_mere.motif_annulation   motif saisi (obligatoire à l'écran)
--   demande_mere.id_annule_par      auteur de l'annulation
--   demande_mere.date_annulation    date de l'annulation
--   validation_demande.decision     nouvelle valeur ANNULE dans l'historique : si une contrainte
--                                   CHECK limite les valeurs, elle est remplacée
--
-- À exécuter AVANT de déployer la version d'achat qui mappe les colonnes. Sans effet sur afg-rh et
-- AFG-process. Rejouable. Aucune donnée existante n'est modifiée.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

ALTER TABLE public.demande_mere ADD COLUMN IF NOT EXISTS motif_annulation TEXT;
ALTER TABLE public.demande_mere ADD COLUMN IF NOT EXISTS id_annule_par    INTEGER
    REFERENCES referentiel.utilisateur (id_utilisateur);
ALTER TABLE public.demande_mere ADD COLUMN IF NOT EXISTS date_annulation  TIMESTAMP;

COMMENT ON COLUMN public.demande_mere.motif_annulation IS 'Motif de l''annulation après validation (statut -2)';
COMMENT ON COLUMN public.demande_mere.id_annule_par IS 'Valideur des Moyens Généraux qui a annulé la demande';
COMMENT ON COLUMN public.demande_mere.date_annulation IS 'Date de l''annulation après validation';

-- Contrainte CHECK éventuelle sur validation_demande.decision (nom variable selon les bases)
DO $$
DECLARE
    c RECORD;
BEGIN
    FOR c IN
        SELECT con.conname
        FROM pg_constraint con
        JOIN pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = ANY (con.conkey)
        WHERE con.conrelid = 'public.validation_demande'::regclass
          AND con.contype = 'c' AND a.attname = 'decision'
    LOOP
        EXECUTE format('ALTER TABLE public.validation_demande DROP CONSTRAINT %I', c.conname);
    END LOOP;
    ALTER TABLE public.validation_demande ADD CONSTRAINT validation_demande_decision_check
        CHECK (decision IN ('APPROUVE', 'REFUSE', 'ANNULE'));
END $$;

COMMIT;

-- Contrôle : 3 lignes attendues
SELECT column_name, data_type FROM information_schema.columns
WHERE table_schema = 'public' AND table_name = 'demande_mere'
  AND column_name IN ('motif_annulation', 'id_annule_par', 'date_annulation');
