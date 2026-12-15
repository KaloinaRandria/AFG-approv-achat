# Scripts SQL

| Dossier | Contenu | Quand |
|---|---|---|
| [`PROD/`](PROD/README.md) | Série numérotée de la **base commune** (`public` achat, `referentiel`, `process`, `rh`) : seul historique du schéma, pour les trois applis | dev → PREPROD → PROD, dans l'ordre des numéros |
| [`FLYWAY.md`](FLYWAY.md) | **Mode d'emploi de Flyway**, qui joue la série `PROD/` (configuration : `pom.xml`, `flyway.conf`) | à chaque mise en production |
| [`copie-rh/`](copie-rh/) | Script 13, à jouer par psql sur une **copie** de la base RH, jamais sur la base commune | première mise en production |
| [`ponctuel/`](ponctuel/) | Scripts de **données** facultatifs, à lancer seulement sur décision métier | à la demande |

Ailleurs :

- `afg-rh/scriptSQL/DEV/` : création de la base de développement `ACHAT_APPROV_DEV` et
  validation du schéma des applis dessus.
- `AFG-process/scriptSQL/PROD/` : premiers rôles de l'appli process (PROD seulement).

Les anciens scripts ponctuels de PREPROD (rôles, séquences, reprise process, correction per
diem, schémas complets d'origine, sauvegarde du 18/11/2026) ont été supprimés le 02/12/2026 :
leur contenu est repris par `PROD/01`, `07`, `08` et `17`, ou n'était plus utile. Ils restent
dans l'historique Git.

## Scripts ponctuels

| Script | Effet | Statut |
|---|---|---|
| `ponctuel/activer_articles_mouvement_stock.sql` | Ne laisse actifs que les 215 articles du fichier « FICHIERS MOUVEMENT STOCK.xlsx », les autres passent inactifs | PREPROD : oui. PROD : **sur décision métier** (voir la fin de `PROD/01`) |
