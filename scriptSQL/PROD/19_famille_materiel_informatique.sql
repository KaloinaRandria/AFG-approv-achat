-- ═════════════════════════════════════════════════════════════════════════════
-- 19 — Familles de matériel informatique : leur sortie de stock est faite par l'IT
--
-- Jusqu'ici, la famille « matériels informatiques » était écrite en dur dans le code
-- (identifiant 19, StockController). Elle devient un paramètre de la famille, modifiable dans
-- l'écran « Familles » (Moyens Généraux, administrateur) :
--
--   1. public.famille.materiel_informatique (booléen, faux par défaut). Les articles d'une famille
--      cochée sont sortis du stock par le rôle IT (bons de sortie), les autres par les Moyens
--      Généraux. Le rôle IT ne voit que ces familles dans l'état du stock.
--   2. Reprise : la famille 19, celle du code jusqu'ici, est cochée. Seulement si aucune famille
--      ne l'est encore : rejouer le script ne revient pas sur un choix fait depuis l'écran.
--
-- À exécuter AVANT de déployer la version d'achat qui mappe la colonne (sinon elle refuse de
-- démarrer : « missing column [materiel_informatique] »). Sans effet sur afg-rh et AFG-process.
-- Rejouable. Retour arrière : ALTER TABLE public.famille DROP COLUMN materiel_informatique;
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

ALTER TABLE public.famille
    ADD COLUMN IF NOT EXISTS materiel_informatique boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN public.famille.materiel_informatique IS
    'Matériel informatique : sortie de stock faite par l''IT (sinon par les Moyens Généraux)';

UPDATE public.famille
   SET materiel_informatique = true
 WHERE id_famille = 19
   AND NOT EXISTS (SELECT 1 FROM public.famille WHERE materiel_informatique);

-- Contrôle : familles de matériel informatique
DO $$
DECLARE
    v_liste text;
BEGIN
    SELECT string_agg(id_famille || ' — ' || coalesce(description, '?'), ', ' ORDER BY id_famille)
      INTO v_liste
      FROM public.famille
     WHERE materiel_informatique;
    IF v_liste IS NULL THEN
        RAISE WARNING 'Aucune famille de matériel informatique : à cocher dans l''écran Familles.';
    ELSE
        RAISE NOTICE 'Familles de matériel informatique : %', v_liste;
    END IF;
END $$;

COMMIT;
