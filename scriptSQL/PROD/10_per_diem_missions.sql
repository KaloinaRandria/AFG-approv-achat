-- Missions et per diem, lot 2 (docs/plan-per-diem-lot2.md) :
--   - lien poste -> catégorie de personnel (dans le schéma public de l'appli achat : le schéma
--     referentiel est partagé avec AFG-process, la catégorie ne sert qu'au per diem) ;
--   - table mission : données de l'ordre de mission et calcul figé du per diem
--     (nb_jours x taux journalier copié du barème) ;
--   - modes de transport.
--
-- À exécuter AVANT de démarrer la version de l'appli qui contient les entités Mission et
-- PosteCategoriePersonnel (ddl-auto=validate). Prérequis : 08 et 09.
-- Rejouable : ne crée que ce qui manque. Aucune donnée existante n'est modifiée.
-- Les droits du login applicatif suivent par les privilèges par défaut (05_login_applicatif.sql).

BEGIN;

-- 1. Lien poste -> catégorie de personnel -----------------------------------------
CREATE TABLE IF NOT EXISTS poste_categorie_personnel (
    id_poste               INTEGER PRIMARY KEY REFERENCES referentiel.poste (id_poste),
    id_categorie_personnel INTEGER NOT NULL REFERENCES categorie_personnel (id_categorie_personnel)
);

-- 2. Missions ---------------------------------------------------------------------
-- Statuts : toutes les valeurs de EtapeMission, dès le lot 2. Circuit : BROUILLON (saisie du
-- RH MAKER) -> VALIDATION_DRH (RH CHECKER) -> VALIDATION_CG -> VALIDATION_SG -> EMISE ; le lot 2
-- n'utilise que BROUILLON et VALIDATION_DRH. Les noms sont enregistrés en base, ne pas les renommer.
CREATE TABLE IF NOT EXISTS mission (
    id_mission             SERIAL PRIMARY KEY,
    id_missionnaire        INTEGER      NOT NULL REFERENCES referentiel.utilisateur (id_utilisateur),
    fonction_missionnaire  VARCHAR(255),
    id_categorie_personnel INTEGER REFERENCES categorie_personnel (id_categorie_personnel),
    id_saisi_par           INTEGER      NOT NULL REFERENCES referentiel.utilisateur (id_utilisateur),
    ville_depart           VARCHAR(100),
    destination            VARCHAR(255) NOT NULL,
    id_zone_mission        INTEGER      NOT NULL REFERENCES zone_mission (id_zone_mission),
    objet                  TEXT         NOT NULL,
    date_depart_aller      DATE         NOT NULL,
    date_arrivee_aller     DATE         NOT NULL,
    date_depart_retour     DATE         NOT NULL,
    date_arrivee_retour    DATE         NOT NULL,
    id_transport           INTEGER      NOT NULL REFERENCES transport (id_transport),
    id_centre_budgetaire   INTEGER REFERENCES centre_budgetaire (id_centre_budgetaire),
    id_bareme_per_diem     INTEGER REFERENCES bareme_per_diem (id_bareme_per_diem),
    taux_journalier        NUMERIC(15, 2),
    id_devise              INTEGER REFERENCES devise (id_devise),
    nb_jours               INTEGER,
    montant_per_diem       NUMERIC(15, 2),
    ajuste                 BOOLEAN      NOT NULL DEFAULT FALSE,
    motif_ajustement       TEXT,
    statut                 VARCHAR(20)  NOT NULL
        CHECK (statut IN ('BROUILLON', 'VALIDATION_DRH', 'VALIDATION_CG', 'VALIDATION_SG',
                          'EMISE', 'PAYEE', 'CLOTUREE', 'REFUSEE', 'ANNULEE')),
    date_creation          TIMESTAMP    NOT NULL,
    date_soumission        TIMESTAMP,
    CONSTRAINT ck_mission_dates CHECK (date_depart_aller <= date_arrivee_aller
        AND date_arrivee_aller <= date_depart_retour
        AND date_depart_retour <= date_arrivee_retour),
    CONSTRAINT ck_mission_nb_jours CHECK (nb_jours IS NULL OR nb_jours > 0),
    CONSTRAINT ck_mission_montant CHECK (montant_per_diem IS NULL OR montant_per_diem >= 0)
);

-- Contrôle de chevauchement des missions d'un même missionnaire
CREATE INDEX IF NOT EXISTS ix_mission_missionnaire_periode
    ON mission (id_missionnaire, date_depart_aller, date_arrivee_retour);
CREATE INDEX IF NOT EXISTS ix_mission_statut ON mission (statut);
CREATE INDEX IF NOT EXISTS ix_mission_saisi_par ON mission (id_saisi_par);

-- 3. Modes de transport -----------------------------------------------------------
INSERT INTO transport (type) SELECT v.type
FROM (VALUES ('Avion'), ('Voiture de service'), ('Taxi-brousse'), ('Bateau')) AS v(type)
WHERE NOT EXISTS (SELECT 1 FROM transport t WHERE lower(t.type) = lower(v.type));

COMMIT;

-- Contrôles
SELECT 'poste_categorie_personnel' AS objet, COUNT(*) AS nb FROM poste_categorie_personnel
UNION ALL SELECT 'mission', COUNT(*) FROM mission
UNION ALL SELECT 'transport', COUNT(*) FROM transport;
