-- ═════════════════════════════════════════════════════════════════════════════
-- 27 — Rôle USER (accès minimal à l'application achat)
--
-- Un compte sans aucun rôle ne peut plus se connecter (MyAuthenticationProvider) : il faut au
-- moins USER. Ce script crée le rôle s'il manque ; il ne l'attribue à personne. Les comptes
-- sans rôle, listés par le contrôle ci-dessous, s'habilitent depuis l'écran Utilisateurs.
--
-- À exécuter EN TANT QUE postgres, connecté à la base commune. Indépendant des autres scripts
-- (seulement la table public.role). Rejouable : un rôle déjà présent est ignoré.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

INSERT INTO public.role (role)
SELECT 'USER'
WHERE NOT EXISTS (SELECT 1 FROM public.role WHERE role = 'USER');

COMMIT;

-- Contrôle : le rôle doit apparaître
SELECT id_role, role FROM public.role WHERE role = 'USER';

-- Comptes actifs sans rôle dans l'application achat : à habiliter
SELECT u.id_utilisateur, u.nom, u.prenom, u.mail
FROM referentiel.utilisateur u
WHERE u.actif
  AND NOT EXISTS (SELECT 1 FROM public.utilisateur_role ur WHERE ur.id_utilisateur = u.id_utilisateur)
ORDER BY u.nom, u.prenom;
