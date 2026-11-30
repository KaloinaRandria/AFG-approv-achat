# Scripts SQL à exécuter en PROD

Base cible : **ACHAT_APPROV_PROD**. Ce dossier ne contient que les scripts qui restent à
exécuter en production, dans l'ordre de leur numéro.

## Ordre d'exécution

| N° | Script | Contenu | Exécuté en PREPROD | Exécuté en PROD |
|----|--------|---------|--------------------|-----------------|
| 01 | `01_alignement_schema_preprod.sql` | Alignement du schéma PROD sur la PREPROD au 25/11/2026 (regroupe les anciens scripts de `scriptSQL/`) | oui | **non** |
| 02 | `02_inventaire_stock.sql` | Inventaires du stock : tables, lien `stock_mere` → `inventaire`, vue de l'historique des mouvements | oui (25/11/2026) | **non** |
| 03 | `03_contre_valeurs_ariary.sql` | Contre-valeurs en ariary enregistrées sur les demandes, bons de commande et bons de livraison, avec reprise de l'existant | non | **non** |
| 04 | `04_devise_xof.sql` | Ajout de la devise XOF (franc CFA BCEAO), cours déduit du cours EUR (parité fixe 655,957) | oui (26/11/2026) | **non** |
| 05 | `05_login_applicatif.sql` | Login PostgreSQL dédié à l'appli (`achat_approv_prod_app`), sans droit de modifier le schéma ; mot de passe à définir à part, puis à reporter dans `application-secret.properties` | oui (26/11/2026) | **non** |
| 06 | `06_schema_referentiel.sql` | Schéma `referentiel` : y déplace utilisateur, poste, service, pdp, utilisateur_validateur, demande_compte ; `search_path` de la base. **À exécuter juste avant de déployer la version de l'appli qui va avec** : l'une ne fonctionne pas sans l'autre | oui (26/11/2026) | **non** |
| 07 | `07_schema_process.sql` | Schéma `process` (tables de l'appli AFG-process, vides, FK vers `referentiel`) et login `process_<env>_app` (lecture seule sur `referentiel`). Sans effet sur l'appli achat. En PREPROD seulement, suivi de `scriptSQL/reprise_process_preprod.sql` | oui (26/11/2026, avec la reprise) | **non** |
| 08 | `08_per_diem_bareme.sql` | Missions et per diem (lots 0 et 1) : rôle `RH`, tables `categorie_personnel`, `zone_mission`, `bareme_per_diem` (taux par jour, versionné, maker / checker). À exécuter avant de démarrer la version qui contient ces entités | oui (26/11/2026 ; première version corrigée par `scriptSQL/per_diem_correction_preprod.sql`) | **non** |
| 09 | `09_per_diem_bareme_initial.sql` | Barème initial de la DRH : 4 catégories, 3 zones (Madagascar, Afrique, Hors Afrique), 12 taux journaliers validés au 01/01/2026 (MGA à Madagascar, XOF à l'étranger). Prérequis : 04 (devise XOF) et 08 | oui (26/11/2026) | **non** |
| 10 | `10_per_diem_missions.sql` | Missions et per diem (lot 2) : tables `poste_categorie_personnel` (lien poste → catégorie, schéma `public`) et `mission` (ordre de mission + calcul figé du per diem), modes de transport (Avion, Voiture de service, Taxi-brousse, Bateau). Prérequis : 08 et 09. À exécuter avant de démarrer la version qui contient ces entités | oui (30/11/2026, première version : sa contrainte de statut admet en plus `SOUMISE` et `SAISIE_RH`, sans gêne) | **non** |
| 11 | `11_per_diem_circuit_ordre_mission.sql` | Missions et per diem (lots 3 et 4) : historique du circuit RH MAKER → DRH → contrôleur de gestion → S.G. (`validation_mission`), numéro d'ordre de mission `NNN/AA` (`compteur_ordre_mission`, colonnes `numero_om`, `annee_om`, `sequence_om`), date de l'ordre, signataire et civilité sur `mission`. Prérequis : 10. Pour continuer la numérotation papier, renseigner le dernier numéro de l'année (commentaire en fin de script) | oui (30/11/2026, schéma validé) | **non** |
| 12 | `12_per_diem_paiement_regularisation.sql` | Missions et per diem (lot 5) : paiements des missions (`paiement_mission` : avance, complément, reversement), décompte réel et annulation sur `mission`, statuts `REGULARISATION_DRH` et `SOLDE_A_REGLER`, décisions élargies de `validation_mission` ; reprise : avance à payer pour les missions déjà émises. Prérequis : 10 et 11 | oui (30/11/2026, schéma validé) | **non** |

> Depuis le 26/11/2026, l'application démarre en `ddl-auto=validate` : elle ne crée plus ni
> table ni colonne. Si un script n'a pas été exécuté, elle refuse de démarrer avec un message
> `Schema-validation: missing table [...]` ou `missing column [...]` : exécuter le script manquant.

## Mode d'emploi

1. Sauvegarder la base PROD (`pg_dump`) et arrêter l'application.
2. Exécuter les scripts **dans l'ordre des numéros**, chacun en entier (psql -f, ou pgAdmin
   en une seule exécution). Chaque script est dans une transaction : en cas d'erreur, rien
   n'est appliqué ; corriger puis relancer le même script.
3. Lire les contrôles affichés en fin de script quand il y en a.
4. Déployer la nouvelle version de l'application, puis la démarrer.
5. Mettre à jour la colonne « Exécuté en PROD » ci-dessus (date).

## Règles pour un nouveau script

- Numéro suivant, nom explicite : `08_<sujet>.sql`.
- Tables du référentiel (utilisateur, poste, service, pdp…) : toujours écrire `referentiel.<table>`.
- Tout dans `BEGIN; … COMMIT;`.
- Rejouable : `CREATE TABLE IF NOT EXISTS`, `ADD COLUMN IF NOT EXISTS`, `CREATE OR REPLACE VIEW`…
- Le tester d'abord en PREPROD, puis l'ajouter au tableau.
- Toute nouvelle entité ou colonne Java a son script ici : l'appli ne crée plus rien elle-même.
- Ne plus modifier un script déjà exécuté en PROD : écrire un nouveau script.
