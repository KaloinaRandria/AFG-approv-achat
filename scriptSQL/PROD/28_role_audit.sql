-- ═════════════════════════════════════════════════════════════════════════════
-- 28 — Rôle AUDIT (consultation de toute l'application achat, sans écriture)
--
-- Le rôle est cité parmi ceux de la base (docs/plan-migration-referentiel.md), mais aucun script
-- de la série ne le créait. Ce script le crée s'il manque ; il ne l'attribue à personne et ne retire aucun rôle.
--
-- AUDIT ne se cumule qu'avec USER : l'application refuse les autres cumuls à l'enregistrement
-- d'un compte. Les cumuls antérieurs, listés par le contrôle ci-dessous, se corrigent depuis
-- l'écran Utilisateurs.
--
-- À exécuter EN TANT QUE postgres, connecté à la base commune. Indépendant des autres scripts
-- (seulement la table public.role). Rejouable : un rôle déjà présent est ignoré.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

INSERT INTO public.role (role)
SELECT 'AUDIT'
WHERE NOT EXISTS (SELECT 1 FROM public.role WHERE role = 'AUDIT');

COMMIT;

-- Contrôle : le rôle doit apparaître
SELECT id_role, role FROM public.role WHERE role = 'AUDIT';

-- Comptes AUDIT qui ont aussi un rôle opérationnel : à corriger
SELECT u.id_utilisateur, u.nom, u.prenom, u.mail, string_agg(r.role, ', ' ORDER BY r.role) AS autres_roles
FROM referentiel.utilisateur u
JOIN public.utilisateur_role ur ON ur.id_utilisateur = u.id_utilisateur
JOIN public.role r ON r.id_role = ur.id_role
WHERE r.role NOT IN ('AUDIT', 'USER')
  AND EXISTS (SELECT 1 FROM public.utilisateur_role ua JOIN public.role ra ON ra.id_role = ua.id_role
              WHERE ua.id_utilisateur = u.id_utilisateur AND ra.role = 'AUDIT')
GROUP BY u.id_utilisateur, u.nom, u.prenom, u.mail
ORDER BY u.nom, u.prenom;
