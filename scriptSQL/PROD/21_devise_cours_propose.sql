-- ═════════════════════════════════════════════════════════════════════════════
-- 21 — Devises : cours proposé chaque jour, officiel seulement une fois validé par la Finance
--
-- L'application lit chaque matin un cours de marché et l'enregistre comme PROPOSITION ; la Finance
-- (ou l'ADMIN) le valide ou saisit un autre cours. Seul public.devise.cours_ariary est officiel.
--
--   cours_propose         cours en attente de validation (NULL = rien à valider)
--   date_cours_propose    date du cours donnée par la source
--   source_cours_propose  source du cours
--
-- Une devise peut aussi être créée sans cours (cours_ariary = 0, date_mise_a_jour vide) : ses
-- documents restent sans contre-valeur en ariary jusqu'à la validation d'un cours.
--
-- Aucune donnée existante n'est modifiée. À exécuter AVANT de déployer la version d'achat qui mappe
-- les colonnes. Sans effet sur afg-rh et AFG-process. Rejouable.
-- Retour arrière : ALTER TABLE public.devise DROP COLUMN … pour chacune des trois colonnes.
-- ═════════════════════════════════════════════════════════════════════════════

BEGIN;

ALTER TABLE public.devise
    ADD COLUMN IF NOT EXISTS cours_propose double precision,
    ADD COLUMN IF NOT EXISTS date_cours_propose timestamp,
    ADD COLUMN IF NOT EXISTS source_cours_propose varchar(255);

ALTER TABLE public.devise ALTER COLUMN date_mise_a_jour DROP NOT NULL;

COMMENT ON COLUMN public.devise.cours_ariary IS
    'Cours officiel en ariary, validé par la Finance (0 = pas encore de cours)';
COMMENT ON COLUMN public.devise.cours_propose IS
    'Cours lu automatiquement, en attente de validation par la Finance (NULL = rien à valider)';
COMMENT ON COLUMN public.devise.date_cours_propose IS
    'Date du cours proposé, donnée par la source';
COMMENT ON COLUMN public.devise.source_cours_propose IS
    'Source du cours proposé';

-- Contrôle : documents en devise étrangère enregistrés sans vrai taux (absent, ou 1 par défaut dans
-- les versions précédentes). Leur contre-valeur en ariary est fausse : à examiner avec la Finance.
DO $$
DECLARE
    v_demandes integer;
    v_bons     integer;
BEGIN
    SELECT count(*) INTO v_demandes
      FROM public.demande_mere x JOIN public.devise d ON d.id_devise = x.id_devise
     WHERE upper(d.acronyme) <> 'MGA' AND (x.taux_change IS NULL OR x.taux_change <= 0 OR x.taux_change = 1);
    SELECT count(*) INTO v_bons
      FROM public.bon_commande_mere x JOIN public.devise d ON d.id_devise = x.id_devise
     WHERE upper(d.acronyme) <> 'MGA' AND (x.taux_change IS NULL OR x.taux_change <= 0 OR x.taux_change = 1);
    RAISE NOTICE 'Documents en devise sans vrai taux : % demande(s), % bon(s) de commande', v_demandes, v_bons;
END $$;

COMMIT;
