-- ═════════════════════════════════════════════════════════════════════════════
-- 17 — Rôles d'achat utilisés par le code mais non créés par les scripts 01 à 16
--
-- Reprend deux anciens scripts ponctuels, exécutés en PREPROD en novembre 2026 et supprimés
-- lors de la réorganisation du 02/12/2026 (voir l'historique Git) :
--   add_role_finance_consult.sql : FINANCE_CONSULT, consultation seule de la vue finance ;
--   add_roles_bon_commande.sql   : MG_CREATOR (saisit le bon de commande manuel et le soumet),
--                                  MG_VALIDATOR (validation des Moyens Généraux).
-- Ces rôles sont lus par GroupeRoles, WorkflowService, MissionReglementService.
--
-- À exécuter EN TANT QUE postgres, connecté à la base commune. Indépendant des autres scripts
-- (seulement la table public.role). Rejouable : un rôle déjà présent est ignoré.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

INSERT INTO public.role (role)
SELECT r FROM (VALUES ('FINANCE_CONSULT'), ('MG_CREATOR'), ('MG_VALIDATOR')) AS v(r)
WHERE NOT EXISTS (SELECT 1 FROM public.role WHERE role = v.r);

COMMIT;

-- Contrôle : les trois rôles doivent apparaître
SELECT id_role, role FROM public.role
WHERE role IN ('FINANCE_CONSULT', 'MG_CREATOR', 'MG_VALIDATOR')
ORDER BY role;
