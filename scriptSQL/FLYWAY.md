# Flyway — base commune (Procure, Process, SIRH)

Flyway joue les scripts de [`PROD/`](PROD/README.md) dans l'ordre des numéros et note ceux qui sont
passés dans `public.flyway_schema_history` : **une seule série, un seul historique**, pour les
quatre schémas (`public`, `referentiel`, `process`, `rh`) donc pour les trois applis.

- Il se lance **à la main, par `postgres`, avant de déployer les WAR**. Il n'est dans aucun WAR :
  les applis ne modifient jamais la base et gardent leurs logins sans droit sur la structure.
- Au démarrage, `ddl-auto=validate` continue de bloquer une appli s'il manque une table ou une colonne.
- Configuration : [`pom.xml`](pom.xml) et [`flyway.conf`](flyway.conf) de ce dossier.

## Commandes

PowerShell, depuis la racine d'`AFG-approv-achat` (JDK 21, `JAVA_HOME` défini). La base est toujours
à choisir, il n'y a pas de valeur par défaut :

```powershell
$env:FLYWAY_URL = "jdbc:postgresql://10.25.10.151:5432/ACHAT_APPROV_PROD"
$env:FLYWAY_USER = "postgres"
$env:FLYWAY_PASSWORD = Read-Host "Mot de passe postgres"      # jamais dans un fichier
```

| Commande | Effet |
|---|---|
| `.\mvnw -f scriptSQL/pom.xml flyway:info` | État : scripts passés et en attente (lecture seule) |
| `.\mvnw -f scriptSQL/pom.xml flyway:migrate` | Joue tous les scripts en attente |
| `.\mvnw -f scriptSQL/pom.xml flyway:migrate "-Dflyway.target=12"` | S'arrête après le script 12 |
| `.\mvnw -f scriptSQL/pom.xml flyway:validate` | Vérifie qu'aucun script déjà passé n'a été modifié |
| `.\mvnw -f scriptSQL/pom.xml flyway:baseline "-Dflyway.baselineVersion=N"` | Une seule fois par base : déclare 01 à N déjà passés, sans les jouer |

À la fin : `Remove-Item Env:FLYWAY_PASSWORD`. Le premier lancement télécharge Flyway (Internet
nécessaire) : lancer `flyway:info` **avant** le jour de la bascule.

Les contrôles de chaque script s'affichent dans la sortie : les lire. Les avertissements
`there is already a transaction in progress` et `already exists, skipping` sont normaux.

## Première mise en production

Étapes A à H du guide `afg-rh/docs/guide-centralisation-utilisateurs.md` § 6 ; Flyway remplace les
`psql -f` des étapes C, D et G. Applis arrêtées et sauvegardes faites (étape B) :

1. `flyway:info` : vérifier que la base affichée est bien `ACHAT_APPROV_PROD`.
2. `flyway:baseline "-Dflyway.baselineVersion=0"` : la base n'est pas vide, mais aucun script n'y est passé.
3. `flyway:migrate "-Dflyway.target=12"`.
4. Import de RH (étape D, points 21 à 23) : copie `RH_EXPORT_PROD`, script
   [`copie-rh/13_copie_rh_vers_schema_rh.sql`](copie-rh/13_copie_rh_vers_schema_rh.sql) **par psql sur
   cette copie**, `pg_dump -n rh`, restauration dans `ACHAT_APPROV_PROD`.
   Si cette étape est oubliée, le script 14 s'arrête sans rien appliquer.
5. `flyway:migrate` : 14 et suivants.
6. Mots de passe, par `postgres` (les logins sont créés sans mot de passe) :
   `ALTER ROLE achat_approv_prod_app PASSWORD '…';`, de même `process_prod_app` et `rh_prod_app`.
7. Dernier numéro d'ordre de mission papier : voir la fin du script 11.
8. Étapes E (premiers rôles de process), F (`SchemaValidationTest` des trois applis), puis
   déploiement : SIRH, Procure, Process.

Le script 16 (achat en lecture seule) passe ici **avant** le déploiement, et non juste après : sans
conséquence tant que l'ancien WAR achat n'est pas redémarré sur cette base.

## PREPROD et DEV

Une seule fois, déclarer ce qui est déjà passé, puis migrer. Vérifier d'abord l'état réel de la base.

| Base | Reprise | Remarque |
|---|---|---|
| `ACHAT_APPROV_PREPROD` | `baselineVersion=17` | Le README indique que 03 n'y est jamais passé : le jouer avant par `psql -f` (rejouable) |
| `ACHAT_APPROV_DEV` | `baselineVersion=18` | État de la sauvegarde du 04/12/2026. 19 à 27 peuvent être rejoués s'ils sont déjà passés |

Une base copiée (`creer_base_dev.ps1`, `restaurer-base-locale.sh`) reprend l'historique Flyway de sa
source : si la source est suivie par Flyway, il n'y a pas de `baseline` à refaire.

## Mises en production suivantes

1. Sauvegarder (`pg_dump -Fc`) et arrêter les applis concernées.
2. `flyway:info`, puis `flyway:migrate`.
3. `SchemaValidationTest`, puis déployer les WAR.

## Règles

- Nom : `NN_<sujet>.sql`, numéro suivant. Un numéro inférieur au dernier passé est refusé.
- Ne plus toucher à un script passé sur une base, **même un commentaire** : Flyway compare leur
  contenu et refuse de continuer (`checksum mismatch`). Écrire un nouveau script.
- Dans `PROD/`, uniquement des scripts de la base commune : tous les scripts numérotés sont joués.
- Écrire les scripts sans commande propre à psql (`\copy`, `\i`…).
- Pas de `flyway:clean` (il viderait la base) : il est désactivé.
- En cas d'erreur, le script en cours est annulé, les précédents restent acquis : corriger et relancer
  `flyway:migrate`. Pas de retour arrière automatique : restaurer la sauvegarde.
