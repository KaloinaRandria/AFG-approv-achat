-- Missions et per diem, lot 5 (docs/plan-per-diem-lot5.md) :
--   - paiement de l'avance par la Finance, complément ou reversement après la régularisation
--     au retour (paiement_mission) ;
--   - décompte réel de la mission et annulation (colonnes de mission) ;
--   - nouveaux statuts REGULARISATION_DRH et SOLDE_A_REGLER, nouvelles décisions de l'historique ;
--   - reprise : avance à payer pour les missions déjà émises.
--
-- À exécuter AVANT de démarrer la version de l'appli qui contient PaiementMission et les nouveaux
-- champs de Mission (ddl-auto=validate). Prérequis : 10 et 11.
-- Rejouable. Sans bloc DO $$ (certains éditeurs SQL découpent le script à chaque « ; »).

BEGIN;

-- Tables de l'appli achat dans « public », quel que soit le schéma courant de la console.
SET LOCAL search_path = public;

-- 1. Statuts de la mission ---------------------------------------------------------
ALTER TABLE mission DROP CONSTRAINT IF EXISTS mission_statut_check;
ALTER TABLE mission DROP CONSTRAINT IF EXISTS ck_mission_statut;
ALTER TABLE mission ADD CONSTRAINT ck_mission_statut
    CHECK (statut IN ('BROUILLON', 'VALIDATION_DRH', 'VALIDATION_CG', 'VALIDATION_SG', 'EMISE', 'PAYEE',
                      'REGULARISATION_DRH', 'SOLDE_A_REGLER', 'CLOTUREE', 'REFUSEE', 'ANNULEE'));

-- 2. Décompte réel (régularisation au retour) et annulation ------------------------
ALTER TABLE mission ADD COLUMN IF NOT EXISTS date_depart_reelle  DATE;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS date_retour_reelle  DATE;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS nb_jours_reels      INTEGER;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS montant_reel        NUMERIC(15, 2);
ALTER TABLE mission ADD COLUMN IF NOT EXISTS id_regularise_par   INTEGER REFERENCES referentiel.utilisateur (id_utilisateur);
ALTER TABLE mission ADD COLUMN IF NOT EXISTS date_regularisation TIMESTAMP;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS motif_annulation    TEXT;
ALTER TABLE mission ADD COLUMN IF NOT EXISTS id_annule_par       INTEGER REFERENCES referentiel.utilisateur (id_utilisateur);
ALTER TABLE mission ADD COLUMN IF NOT EXISTS date_annulation     TIMESTAMP;

ALTER TABLE mission DROP CONSTRAINT IF EXISTS ck_mission_dates_reelles;
ALTER TABLE mission ADD CONSTRAINT ck_mission_dates_reelles
    CHECK (date_depart_reelle IS NULL OR date_retour_reelle IS NULL OR date_depart_reelle <= date_retour_reelle);
ALTER TABLE mission DROP CONSTRAINT IF EXISTS ck_mission_nb_jours_reels;
ALTER TABLE mission ADD CONSTRAINT ck_mission_nb_jours_reels CHECK (nb_jours_reels IS NULL OR nb_jours_reels > 0);

-- 3. Décisions de l'historique -----------------------------------------------------
ALTER TABLE validation_mission DROP CONSTRAINT IF EXISTS validation_mission_decision_check;
ALTER TABLE validation_mission DROP CONSTRAINT IF EXISTS ck_validation_mission_decision;
ALTER TABLE validation_mission ADD CONSTRAINT ck_validation_mission_decision
    CHECK (decision IN ('SOUMISSION', 'APPROBATION', 'REFUS', 'RENVOI', 'PAIEMENT', 'REGULARISATION', 'ANNULATION'));

-- 4. Paiements d'une mission -------------------------------------------------------
-- AVANCE et COMPLEMENT : la banque paie le missionnaire ; REVERSEMENT : le missionnaire rembourse.
CREATE TABLE IF NOT EXISTS paiement_mission (
    id_paiement_mission SERIAL PRIMARY KEY,
    id_mission          INTEGER        NOT NULL REFERENCES mission (id_mission) ON DELETE CASCADE,
    type                VARCHAR(20)    NOT NULL CHECK (type IN ('AVANCE', 'COMPLEMENT', 'REVERSEMENT')),
    montant             NUMERIC(15, 2) NOT NULL CHECK (montant > 0),
    id_devise           INTEGER        NOT NULL REFERENCES devise (id_devise),
    statut              VARCHAR(20)    NOT NULL CHECK (statut IN ('A_REGLER', 'REGLE', 'ANNULE')),
    date_creation       TIMESTAMP      NOT NULL,
    mode_reglement      VARCHAR(20)    CHECK (mode_reglement IS NULL
                                              OR mode_reglement IN ('VIREMENT', 'CHEQUE', 'ESPECES', 'MOBILE_MONEY')),
    reference           VARCHAR(100),
    date_reglement      DATE,
    id_regle_par        INTEGER REFERENCES referentiel.utilisateur (id_utilisateur),
    commentaire         TEXT
);
CREATE INDEX IF NOT EXISTS ix_paiement_mission_mission ON paiement_mission (id_mission);
CREATE INDEX IF NOT EXISTS ix_paiement_mission_statut ON paiement_mission (statut);
-- Un seul paiement en attente par mission
CREATE UNIQUE INDEX IF NOT EXISTS ux_paiement_mission_a_regler ON paiement_mission (id_mission)
    WHERE statut = 'A_REGLER';

-- 5. Reprise : avance à payer pour les missions émises avant le lot 5 --------------
INSERT INTO paiement_mission (id_mission, type, montant, id_devise, statut, date_creation)
SELECT m.id_mission, 'AVANCE', m.montant_per_diem, m.id_devise, 'A_REGLER', now()
FROM mission m
WHERE m.statut = 'EMISE'
  AND m.montant_per_diem > 0 AND m.id_devise IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM paiement_mission p WHERE p.id_mission = m.id_mission AND p.type = 'AVANCE');

COMMIT;

-- Contrôles
SELECT 'paiement_mission' AS objet, COUNT(*) AS nb FROM paiement_mission
UNION ALL SELECT 'avances à régler', COUNT(*) FROM paiement_mission WHERE type = 'AVANCE' AND statut = 'A_REGLER'
UNION ALL SELECT 'missions émises', COUNT(*) FROM mission WHERE statut = 'EMISE';
