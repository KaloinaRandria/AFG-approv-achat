-- Missions et per diem, lots 3 et 4 (docs/plan-per-diem.md §4, §6.3, §8) :
--   - circuit de validation RH MAKER (saisie) -> RH CHECKER (DRH) -> contrôleur de gestion -> S.G. :
--     historique des décisions (validation_mission) ;
--   - ordre de mission : civilité du missionnaire, numéro NNN/AA attribué à la validation S.G.
--     (compteur_ordre_mission), date de l'ordre et signataire.
--
-- À exécuter AVANT de démarrer la version de l'appli qui contient ValidationMission,
-- CompteurOrdreMission et les nouveaux champs de Mission (ddl-auto=validate). Prérequis : 10.
-- Rejouable : ne crée que ce qui manque. Aucune donnée existante n'est modifiée.

BEGIN;

-- Tables de l'appli achat dans « public », quel que soit le schéma courant de la console
-- (les tables du référentiel sont écrites referentiel.<table>). Limité à cette transaction.
SET LOCAL search_path = public;

-- 1. Ordre de mission : civilité, numéro, date, signataire ------------------------
ALTER TABLE mission ADD COLUMN IF NOT EXISTS civilite      VARCHAR(10);
ALTER TABLE mission ADD COLUMN IF NOT EXISTS numero_om     VARCHAR(10);
ALTER TABLE mission ADD COLUMN IF NOT EXISTS annee_om      INTEGER;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS sequence_om   INTEGER;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS date_ordre    DATE;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS id_signataire INTEGER REFERENCES referentiel.utilisateur (id_utilisateur);

-- Sans bloc DO $$ … $$ : certains éditeurs SQL (DBeaver…) découpent le script à chaque « ; ».
-- Supprimer puis recréer la contrainte garde le script rejouable.
ALTER TABLE mission DROP CONSTRAINT IF EXISTS ck_mission_civilite;
ALTER TABLE mission ADD CONSTRAINT ck_mission_civilite
    CHECK (civilite IS NULL OR civilite IN ('MONSIEUR', 'MADAME'));

CREATE UNIQUE INDEX IF NOT EXISTS ux_mission_numero_om ON mission (numero_om) WHERE numero_om IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_mission_annee_sequence_om ON mission (annee_om, sequence_om)
    WHERE sequence_om IS NOT NULL;

-- 2. Historique du circuit ---------------------------------------------------------
-- etape : statut de la mission au moment de la décision ; decision : SOUMISSION (RH MAKER),
-- APPROBATION, REFUS, RENVOI (DRH -> RH MAKER).
CREATE TABLE IF NOT EXISTS validation_mission (
    id_validation_mission SERIAL PRIMARY KEY,
    id_mission            INTEGER     NOT NULL REFERENCES mission (id_mission) ON DELETE CASCADE,
    etape                 VARCHAR(20) NOT NULL,
    decision              VARCHAR(20) NOT NULL
        CHECK (decision IN ('SOUMISSION', 'APPROBATION', 'REFUS', 'RENVOI')),
    id_acteur             INTEGER     NOT NULL REFERENCES referentiel.utilisateur (id_utilisateur),
    date_decision         TIMESTAMP   NOT NULL,
    commentaire           TEXT
);
CREATE INDEX IF NOT EXISTS ix_validation_mission_mission ON validation_mission (id_mission, date_decision);

-- 3. Compteur des numéros d'ordre de mission (un par année) ------------------------
CREATE TABLE IF NOT EXISTS compteur_ordre_mission (
    annee          INTEGER PRIMARY KEY,
    dernier_numero INTEGER NOT NULL DEFAULT 0 CHECK (dernier_numero >= 0)
);

-- La numérotation papier de 2026 est déjà avancée (ex. 093/26) : pour continuer à la suite,
-- renseigner le dernier numéro attribué AVANT la première validation S.G. dans l'appli, ex. :
--   INSERT INTO compteur_ordre_mission (annee, dernier_numero) VALUES (2026, 93)
--   ON CONFLICT (annee) DO UPDATE SET dernier_numero = EXCLUDED.dernier_numero;

COMMIT;

-- Contrôles
SELECT 'validation_mission' AS objet, COUNT(*) AS nb FROM validation_mission
UNION ALL SELECT 'compteur_ordre_mission', COUNT(*) FROM compteur_ordre_mission
UNION ALL SELECT 'mission', COUNT(*) FROM mission;
