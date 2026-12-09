-- ═════════════════════════════════════════════════════════════════════════════
-- 22 — Paramètres de l'application modifiables par l'administrateur
--
-- Table clé / valeur public.parametre_application, modifiée depuis l'écran Administration →
-- Paramètres des documents (rôle ADMIN). Premier paramètre : PIED_DE_PAGE_DOCUMENT, mentions
-- légales en bas des documents imprimés (ordre de mission…), une ligne par ligne affichée.
--
--   code              identifiant du paramètre (constante côté Java : ParametreApplication.Code)
--   valeur            texte du paramètre
--   date_modification dernière modification
--   id_modifie_par    administrateur qui l'a faite (NULL pour la valeur initiale)
--
-- Le login applicatif reçoit ses droits par les privilèges par défaut du script 05.
-- À exécuter AVANT de déployer la version d'achat qui mappe la table. Sans effet sur afg-rh et
-- AFG-process. Rejouable : la valeur initiale n'écrase pas une valeur déjà modifiée.
-- Retour arrière : DROP TABLE public.parametre_application;
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

CREATE TABLE IF NOT EXISTS public.parametre_application (
    code              VARCHAR(50) PRIMARY KEY,
    valeur            TEXT        NOT NULL,
    date_modification TIMESTAMP   NOT NULL DEFAULT now(),
    id_modifie_par    INTEGER REFERENCES referentiel.utilisateur (id_utilisateur)
);

COMMENT ON TABLE public.parametre_application IS
    'Paramètres de l''application modifiables par l''administrateur (écran Paramètres des documents)';
COMMENT ON COLUMN public.parametre_application.code IS
    'Identifiant du paramètre (ParametreApplication.Code), ex. PIED_DE_PAGE_DOCUMENT';
COMMENT ON COLUMN public.parametre_application.valeur IS
    'Valeur ; pour PIED_DE_PAGE_DOCUMENT, une ligne de texte par ligne du pied de page';
COMMENT ON COLUMN public.parametre_application.id_modifie_par IS
    'Administrateur auteur de la dernière modification (NULL = valeur initiale du script)';

INSERT INTO public.parametre_application (code, valeur)
VALUES ('PIED_DE_PAGE_DOCUMENT',
        'AFG BANK MADAGASCAR SOCIETE ANONYME AU CAPITAL DE MGA 95 000 000 000' || E'\n' ||
        'SIEGE SOCIAL IMMEUBLE GATEWAY – ANKORONDRANO - Rue Seth RANOHISOA - 101 ANTANANARIVO – BP 103 - ANTANINARENINA' || E'\n' ||
        'RCS 2023B00266 - NIF 5017735499 – STAT 64191 11 2023 0 10266')
ON CONFLICT (code) DO NOTHING;

COMMIT;
