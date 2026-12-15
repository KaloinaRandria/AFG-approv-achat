-- ═════════════════════════════════════════════════════════════════════════════
-- 29 — Journal des extractions de l'audit
--
-- Chaque fichier extrait par le rôle AUDIT (liste Excel, dossier d'une demande) est tracé avant
-- d'être remis : qui, quand, quelles données, quels filtres, empreinte SHA-256 du fichier.
-- Écran : menu Administration → Journal des extractions (AUDIT, ADMIN).
--
-- Le login de l'application achat peut ajouter et lire des lignes, pas les modifier ni les supprimer.
--
-- À exécuter EN TANT QUE postgres, AVANT de déployer la version d'achat qui mappe la table.
-- Sans effet sur afg-rh et AFG-process. Rejouable.
-- Retour arrière : DROP TABLE public.journal_extraction;
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

CREATE TABLE IF NOT EXISTS public.journal_extraction (
    id_journal_extraction BIGSERIAL    PRIMARY KEY,
    date_extraction       TIMESTAMP    NOT NULL DEFAULT now(),
    id_utilisateur        INTEGER      NOT NULL REFERENCES referentiel.utilisateur (id_utilisateur),
    type_extraction       VARCHAR(30)  NOT NULL,
    reference             VARCHAR(50),
    filtres               TEXT,
    nb_lignes             INTEGER      NOT NULL,
    nom_fichier           VARCHAR(255) NOT NULL,
    empreinte             VARCHAR(64)  NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_journal_extraction_date ON public.journal_extraction (date_extraction DESC);

COMMENT ON TABLE public.journal_extraction IS
    'Fichiers extraits par l''audit ; ajout seulement pour le login de l''application';
COMMENT ON COLUMN public.journal_extraction.type_extraction IS
    'Données extraites (TypeExtraction côté Java), ex. BONS_COMMANDE, DOSSIER_DEMANDE';
COMMENT ON COLUMN public.journal_extraction.reference IS
    'Numéro de la demande pour un dossier, NULL pour une liste';
COMMENT ON COLUMN public.journal_extraction.filtres IS
    'Filtres appliqués, en clair ; NULL = liste complète';
COMMENT ON COLUMN public.journal_extraction.empreinte IS
    'SHA-256 du fichier remis (hexadécimal)';

-- Les privilèges par défaut (script 05) donnent aussi UPDATE, DELETE et TRUNCATE : retirés ici.
-- Pas de login applicatif sur une base locale : rien à retirer.
DO $$
DECLARE
    v_login text := lower(current_database()) || '_app';
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = v_login) THEN
        EXECUTE format('REVOKE UPDATE, DELETE, TRUNCATE ON public.journal_extraction FROM %I', v_login);
    ELSE
        RAISE NOTICE 'Login % introuvable : droits inchangés', v_login;
    END IF;
END $$;

COMMIT;

-- Contrôle : droits du login de l'application (attendu : INSERT, REFERENCES, SELECT)
SELECT grantee, string_agg(privilege_type, ', ' ORDER BY privilege_type) AS droits
FROM information_schema.role_table_grants
WHERE table_schema = 'public' AND table_name = 'journal_extraction' AND grantee = lower(current_database()) || '_app'
GROUP BY grantee;
