# Scripts SQL de la base commune (à exécuter en PROD)

Base cible : la **base commune** `ACHAT_APPROV_PROD` (même série sur `ACHAT_APPROV_PREPROD` et
`ACHAT_APPROV_DEV`). Elle porte les schémas `public` (achat), `referentiel` (utilisateurs, postes,
directions), `process` (AFG-process) et `rh` (afg-rh). Ce dossier est **le seul historique du
schéma de cette base**, pour les trois applis : toute évolution d'une table de `rh`, `process` ou
`referentiel` a aussi son script ici.

Guide complet de la centralisation (ordre détaillé de mise en production, commandes, retour
arrière) : `afg-rh/docs/guide-centralisation-utilisateurs.md`.

## Ordre d'exécution

La série est jouée par **Flyway**, lancé par `postgres` : mode d'emploi dans
[`../FLYWAY.md`](../FLYWAY.md). Exception : le 13, joué par psql sur une copie de la base RH, est dans
[`../copie-rh/`](../copie-rh/). `afterMigrate.sql` n'est pas un script de la série : Flyway le lance
après chaque passage pour fermer son historique aux logins applicatifs.

| N° | Script | Contenu | PREPROD | PROD |
|----|--------|---------|---------|------|
| 01 | `01_alignement_schema_preprod.sql` | Alignement du schéma PROD sur la PREPROD au 25/11/2026 (regroupe les anciens scripts ponctuels de PREPROD) | oui | **non** |
| 02 | `02_inventaire_stock.sql` | Inventaires du stock : tables, lien `stock_mere` → `inventaire`, vue de l'historique des mouvements | oui (25/11/2026) | **non** |
| 03 | `03_contre_valeurs_ariary.sql` | Contre-valeurs en ariary enregistrées sur les demandes, bons de commande et bons de livraison, avec reprise de l'existant. **Jamais joué en PREPROD : le répéter sur une copie avant la PROD** | **non** | **non** |
| 04 | `04_devise_xof.sql` | Ajout de la devise XOF (franc CFA BCEAO), cours déduit du cours EUR (parité fixe 655,957) | oui (26/11/2026) | **non** |
| 05 | `05_login_applicatif.sql` | Login de l'appli achat (`achat_approv_<env>_app`), sans droit de modifier le schéma ; mot de passe à définir ensuite (`ALTER ROLE … PASSWORD`) | oui (26/11/2026) | **non** |
| 06 | `06_schema_referentiel.sql` | Schéma `referentiel` : y déplace utilisateur, poste, service, pdp, utilisateur_validateur, demande_compte ; `search_path` de la base | oui (26/11/2026) | **non** |
| 07 | `07_schema_process.sql` | Schéma `process` (tables vides, FK vers `referentiel`) et login `process_<env>_app` (lecture seule sur `referentiel`) | oui (26/11/2026, suivi de la reprise des données de `PROCESS_PREPROD`, PREPROD seulement) | **non** |
| 08 | `08_per_diem_bareme.sql` | Per diem (lots 0 et 1) : rôle `RH`, tables `categorie_personnel`, `zone_mission`, `bareme_per_diem` | oui (26/11/2026, puis corrigée) | **non** |
| 09 | `09_per_diem_bareme_initial.sql` | Barème initial de la DRH (4 catégories, 3 zones, 12 taux au 01/01/2026). Prérequis : 04 et 08 | oui (26/11/2026) | **non** |
| 10 | `10_per_diem_missions.sql` | Per diem (lot 2) : `poste_categorie_personnel`, `mission`, modes de transport. Prérequis : 08 et 09 | oui (30/11/2026) | **non** |
| 11 | `11_per_diem_circuit_ordre_mission.sql` | Per diem (lots 3 et 4) : circuit de validation, numéro d'ordre de mission `NNN/AA`. Renseigner le dernier numéro papier de l'année (fin du script) | oui (30/11/2026) | **non** |
| 12 | `12_per_diem_paiement_regularisation.sql` | Per diem (lot 5) : paiements, décompte réel, annulation, régularisation | oui (30/11/2026) | **non** |
| 13 | `../copie-rh/13_copie_rh_vers_schema_rh.sql` | **Hors Flyway.** **Sur une copie de la base RH** (nom contenant `EXPORT`, `MIGR` ou `COPIE`) : `public` → `rh`. Puis `pg_dump -n rh` de la copie, restauré dans la base commune (voir plus bas) | oui (02/12/2026) | **non** |
| 14 | `14_schema_rh_droits.sql` | Login de l'appli afg-rh (`rh_<env>_app`) et ses droits (`rh` + `referentiel`), `poste.categorie`, `collaborateur.id_utilisateur`, tables de correspondance | oui (02/12/2026) | **non** |
| 15 | `15_reprise_referentiel.sql` | Reprise : afg-rh devient la source du référentiel (directions, postes, utilisateurs ; RH fait foi). **Une seule fois**, applis arrêtées ; lire les contrôles | oui (02/12/2026) | **non** |
| 16 | `16_achat_lecture_seule.sql` | Achat en lecture seule sur `utilisateur`, `poste`, `service`. **Après** le déploiement de la version d'achat qui ne les modifie plus | oui (02/12/2026) | **non** |
| 17 | `17_roles_complementaires.sql` | Rôles `FINANCE_CONSULT`, `MG_CREATOR`, `MG_VALIDATOR` (utilisés par le code, absents des scripts précédents). Indépendant des autres | oui (anciens scripts ponctuels, nov. 2026) | **non** |
| 18 | `18_referentiel_matricule_photo.sql` | Décision D7 : `referentiel.utilisateur.matricule` (unique quand renseigné), reprise des matricules et des miniatures de photo depuis `rh`, achat en lecture seule sur `referentiel.pdp`. Après 15, **avant** de déployer la version d'afg-rh qui mappe `matricule`. S'arrête si deux collaborateurs ont le même matricule | **non** | **non** |
| 19 | `19_famille_materiel_informatique.sql` | `famille.materiel_informatique` : familles dont la sortie de stock est faite par l'IT (remplace l'identifiant 19 écrit dans le code) ; reprise : la famille 19 est cochée. **Avant** de déployer la version d'achat qui mappe la colonne | **non** | **non** |
| 20 | `20_paiement_direct_taux_finance.sql` | `paiement_direct` : devise, montant payé, taux en ariary saisi par la Finance au paiement, date du taux, montant payé en ariary. **Avant** de déployer la version d'achat qui mappe les colonnes | **non** | **non** |
| 21 | `21_devise_cours_propose.sql` | `devise` : cours proposé chaque jour, en attente de validation par la Finance (valeur, date, source) ; devise possible sans cours. Contrôle : documents en devise sans vrai taux. **Avant** de déployer la version d'achat qui mappe les colonnes | **non** | **non** |
| 22 | `22_parametre_application.sql` | `parametre_application` : paramètres modifiables par l'ADMIN (écran Paramètres des documents) ; valeur initiale du pied de page des documents (`PIED_DE_PAGE_DOCUMENT`). **Avant** de déployer la version d'achat qui mappe la table | **non** | **non** |
| 23 | `23_process_formation.sql` | AFG-process : suivi des formations (`process.formation`, `process.formation_participant`). Prérequis : 07. **Avant** de déployer la version de process qui mappe ces tables | **non** | **non** |
| 24 | `24_annulation_demande.sql` | Annulation d'une demande validée : `demande_mere.motif_annulation`, `id_annule_par`, `date_annulation` ; valeur `ANNULE` dans `validation_demande.decision`. **Avant** de déployer la version d'achat qui mappe les colonnes | **non** | **non** |
| 25 | `25_mission_id_prefixe.sql` | Identifiant de mission préfixé (`MS` + 8 chiffres) : `mission.id_mission`, `validation_mission.id_mission`, `paiement_mission.id_mission` passent en `VARCHAR(20)`, reprise `12` → `MS00000012`, numéro tiré de `mission_id_mission_seq` par l'appli. Les liens déjà envoyés par mail ne fonctionnent plus. **Avant** de déployer la version d'achat qui mappe l'id en chaîne | **non** | **non** |
| 26 | `26_role_dg.sql` | Rôle `DG` (Directeur Général) : valide les missions dont le S.G. est le missionnaire (étape « En attente S.G. »). Attribuer ensuite le rôle au compte du D.G. Facultatif pour démarrer l'appli, nécessaire pour valider une mission du S.G. | **non** | **non** |
| 27 | `27_role_user.sql` | Rôle `USER` (accès minimal), créé s'il manque : un compte sans rôle ne peut plus se connecter à l'appli achat. **Avant** de déployer cette version, puis habiliter les comptes sans rôle (écran Utilisateurs). Côté process, l'appli crée elle-même son rôle `USER` au démarrage | **non** | **non** |
| 28 | `28_role_audit.sql` | Rôle `AUDIT` (consultation sans écriture), créé s'il manque. Liste les comptes AUDIT qui ont aussi un rôle opérationnel : cumul désormais refusé par l'appli, à corriger dans l'écran Utilisateurs. Facultatif pour démarrer l'appli | **non** | **non** |
| 29 | `29_journal_extraction.sql` | `journal_extraction` : trace des fichiers extraits par l'audit (qui, quand, filtres, empreinte) ; le login de l'appli achat peut ajouter et lire, pas modifier ni supprimer. **Avant** de déployer la version d'achat qui mappe la table | **non** | **non** |
| 30 | `30_piste_audit_connexions.sql` | `journal_connexion` : connexions, échecs et déconnexions (ajout et lecture seulement pour le login de l'appli achat) ; vue `v_piste_audit` : tous les historiques réunis. **Avant** de déployer la version d'achat qui mappe la table | **non** | **non** |
| 31 | `31_annulation_paiement_direct.sql` | Annulation d'un paiement direct non payé, même transmis à la Finance : valeurs `ANNULEE`, `ANNULE`, `PAIEMENT_ANNULE`, reprise des paiements restés « à transmettre » sur des demandes annulées, `v_piste_audit`. Prérequis : 24 et 30. **Avant** de déployer la version d'achat qui écrit ces valeurs | **non** | **non** |
| 32 | `32_annulation_confirmation_finance.sql` | Annulation d'un paiement direct déjà transmis : demande des Moyens Généraux, confirmée ou refusée par la Finance. `paiement_direct.id_annulation_demandee_par`, `date_annulation_demandee`, `motif_annulation_demandee` ; actions `ANNULATION_DEMANDEE` et `ANNULATION_REFUSEE` ; `v_piste_audit`. Prérequis : 31. **Avant** de déployer la version d'achat qui mappe les colonnes | **non** | **non** |
| 33 | `33_interim.sql` | Intérim des validations : `referentiel.interim` (un seul intérimaire à la fois par titulaire ; achat ne modifie que la décision et la révocation, aucune suppression ; lecture pour process), `validation_demande.id_titulaire`, `v_piste_audit`. Prérequis : 32. **Avant** de déployer la version d'achat qui mappe la table | **non** | **non** |
| 34 | `34_interim_bc_missions.sql` | Intérim des bons de commande, des missions et des inventaires : personne remplacée sur chaque décision (`bon_commande_mere.id_valide_mg_pour`, `id_valide_sg_pour`, `id_rejete_pour`, `validation_mission.id_titulaire`, `inventaire_evenement.id_titulaire`), `v_piste_audit`. Prérequis : 33. **Avant** de déployer la version d'achat qui mappe les colonnes | **non** | **non** |

Après ces scripts, en PROD seulement : premiers rôles de l'appli process,
`AFG-process/scriptSQL/PROD/` (voir son README).

### Import du schéma rh (entre 13 et 14)

```powershell
pg_dump -h 10.25.10.151 -U postgres -n rh --no-owner --no-privileges -f rh.sql RH_EXPORT_PROD
psql -h 10.25.10.151 -U postgres -d ACHAT_APPROV_PROD -v ON_ERROR_STOP=1 -f rh.sql
```

> Les applis démarrent en `ddl-auto=validate` : elles ne créent ni ne modifient aucune table.
> Si un script n'a pas été exécuté, l'appli refuse de démarrer (`Schema-validation: missing
> table [...]` ou `missing column [...]`) : exécuter le script manquant.

## Mode d'emploi

1. Sauvegarder la base (`pg_dump -Fc`) et arrêter les applis concernées.
2. Lancer `flyway:info` puis `flyway:migrate` ([`../FLYWAY.md`](../FLYWAY.md)). Chaque script est dans
   une transaction : en cas d'erreur, il n'est pas appliqué ; corriger puis relancer. Ne plus jouer
   ces scripts par psql ou pgAdmin sur une base suivie par Flyway : il ne le saurait pas.
3. Lire les contrôles affichés en fin de script.
4. Lancer `SchemaValidationTest` de chaque appli, déployer, démarrer.
5. Mettre à jour les colonnes PREPROD / PROD ci-dessus (date).

## Règles pour un nouveau script

- Numéro suivant (`NN_<sujet>.sql`), nom explicite ; pas de commande propre à psql (`\i`, `\copy`…).
- Toujours préfixer les tables : `public.`, `referentiel.`, `rh.`, `process.`.
- Tout dans `BEGIN; … COMMIT;`, rejouable (`IF NOT EXISTS`, `CREATE OR REPLACE VIEW`…).
- D'abord sur la base de dev `ACHAT_APPROV_DEV` (`afg-rh/scriptSQL/DEV/`), puis PREPROD, puis PROD.
- Toute nouvelle entité ou colonne Java a son script ici : aucune appli ne crée rien elle-même.
- Ne plus modifier un script déjà passé sur une base suivie par Flyway, même un commentaire : en
  écrire un nouveau.
- Les colonnes ajoutées au référentiel sont nullables ou ont une valeur par défaut (les trois
  applis mappent ces tables).
