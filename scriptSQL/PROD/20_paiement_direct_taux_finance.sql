-- ═════════════════════════════════════════════════════════════════════════════
-- 20 — Paiements directs : la Finance saisit le taux en ariary au moment du paiement
--
-- Jusqu'ici, le seul taux d'une demande en devise était celui copié quand les Moyens Généraux
-- choisissent la devise : il reste le taux indicatif du circuit de validation. Le taux réel est
-- saisi par la Finance quand elle confirme le paiement, et enregistré sur le paiement :
--
--   id_devise            devise du paiement (celle de la demande)
--   montant_paye         montant payé, dans cette devise
--   taux_change          cours de la devise en ariary retenu par la Finance (1 pour l'ariary)
--   date_taux            date de ce cours
--   montant_paye_ariary  montant payé en ariary = montant_paye × taux_change, au centime
--
-- Les paiements déjà faits gardent ces colonnes vides (payés avant la saisie du taux).
-- À exécuter AVANT de déployer la version d'achat qui mappe les colonnes. Sans effet sur afg-rh
-- et AFG-process. Rejouable. Retour arrière : ALTER TABLE public.paiement_direct DROP COLUMN …
-- pour chacune des cinq colonnes.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

ALTER TABLE public.paiement_direct
    ADD COLUMN IF NOT EXISTS id_devise integer REFERENCES public.devise (id_devise),
    ADD COLUMN IF NOT EXISTS montant_paye double precision,
    ADD COLUMN IF NOT EXISTS taux_change double precision,
    ADD COLUMN IF NOT EXISTS date_taux date,
    ADD COLUMN IF NOT EXISTS montant_paye_ariary double precision;

COMMENT ON COLUMN public.paiement_direct.montant_paye IS
    'Montant payé, dans la devise du paiement';
COMMENT ON COLUMN public.paiement_direct.taux_change IS
    'Cours de la devise en ariary saisi par la Finance au paiement (1 pour l''ariary)';
COMMENT ON COLUMN public.paiement_direct.date_taux IS
    'Date du cours saisi par la Finance';
COMMENT ON COLUMN public.paiement_direct.montant_paye_ariary IS
    'Montant payé en ariary (montant_paye × taux_change, au centime)';

-- Contrôle : paiements directs payés sans taux (antérieurs à ce script)
DO $$
DECLARE
    v_nb integer;
BEGIN
    SELECT count(*) INTO v_nb FROM public.paiement_direct
     WHERE statut = 'PAYEE' AND taux_change IS NULL;
    RAISE NOTICE 'Paiements directs payés sans taux enregistré (avant ce script) : %', v_nb;
END $$;

COMMIT;
