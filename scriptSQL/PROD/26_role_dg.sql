-- ═════════════════════════════════════════════════════════════════════════════
-- 26 — Rôle DG (Directeur Général) : validation des missions du S.G.
--
-- Circuit des missions (per diem) : à l'étape « En attente S.G. » (VALIDATION_SG), c'est le D.G.
-- qui valide et émet l'ordre de mission quand le missionnaire est le S.G. (compte ayant le rôle SG) ;
-- pour tous les autres missionnaires, le S.G. valide comme avant.
-- Lu par EtapeMission.ROLE_DG, GroupeRoles. Attribuer ensuite le rôle au compte du D.G.
-- (écran Utilisateurs).
--
-- À exécuter EN TANT QUE postgres, connecté à la base commune. Indépendant des autres scripts
-- (seulement la table public.role). Rejouable : un rôle déjà présent est ignoré.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

INSERT INTO public.role (role)
SELECT 'DG'
WHERE NOT EXISTS (SELECT 1 FROM public.role WHERE role = 'DG');

COMMIT;

-- Contrôle : le rôle doit apparaître
SELECT id_role, role FROM public.role WHERE role = 'DG';
