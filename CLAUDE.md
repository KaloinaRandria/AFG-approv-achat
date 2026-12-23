# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Présentation

Application interne d'achats et d'approvisionnement d'AFG Bank (Madagascar) : demandes d'achat / d'approvisionnement avec circuit de validation à plusieurs niveaux, bons de commande, bons de livraison, stock et bons de sortie, fournisseurs, devises, et un module per diem / ordre de mission en cours. Le code, les commentaires, l'interface, les messages de commit et la documentation sont en **français** : continuer à écrire en français.

Pile : Spring Boot 3.3 (Java 21), Spring MVC + Thymeleaf (rendu serveur, Bootstrap/jQuery/DataTables via webjars), Spring Security avec authentification Active Directory (LDAP), Spring Data JPA sur PostgreSQL, Hibernate Search (Lucene, index dans `./lucene-index`), Lombok, packagé en WAR. Context path : `/AFG-approv-achat`.

## Commandes

JDK : `C:\Users\STG00067\.jdks\ms-21.0.9` (définir `JAVA_HOME`). Utiliser le wrapper Maven ; `-o` (hors ligne) fonctionne une fois les dépendances en cache.

```powershell
.\mvnw -o compile
.\mvnw -o test
.\mvnw -o test "-Dtest=WorkflowServiceTest"
.\mvnw -o test "-Dtest=WorkflowServiceTest#nomDeLaMethode"
.\mvnw test "-Dtest=SchemaValidationTest" "-Dschema.validation=true"
```

- Les tests unitaires sont en JUnit 5 + Mockito (`@ExtendWith(MockitoExtension.class)`), sans contexte Spring ni base.
- `SchemaValidationTest` est ignoré sans `-Dschema.validation=true` : il ne charge que la couche JPA, en lecture seule, sur la vraie base, et vérifie que les entités correspondent aux tables. Le lancer après toute modification d'entité.
- Lancer l'application (profil dev, port 8081) via l'entrée `afg-dev` de `.claude/launch.json` (`.claude/run-dev.cmd`). **Demander à l'utilisateur avant de démarrer l'application** : il n'y a pas de base locale, elle se connecte à la base de développement partagée `ACHAT_APPROV_DEV` (voir ci-dessous).

## Configuration et profils

- `application.properties` = valeurs de production ; pointe sur `ACHAT_APPROV_PREPROD` sur `10.25.10.151` (le même serveur PostgreSQL que la PROD).
- `application-secret.properties` (ignoré par Git, modèle dans `application-secret.properties.example`) : mot de passe de la base, mot de passe LDAP, clé AES du mot de passe SMTP, mot de passe des comptes de test.
- Profil `dev` (`application-dev.properties`) : base de développement `ACHAT_APPROV_DEV` (copie de la PREPROD) avec le login `achat_approv_dev_app` (mot de passe : clé `dev.datasource.password` dans `application-secret.properties`) ; ne jamais développer sur `ACHAT_APPROV_PREPROD`, réservée à la recette. Base recréée par `afg-rh/scriptSQL/DEV/creer_base_dev.ps1` (guide : `afg-rh/docs/guide-centralisation-utilisateurs.md` § 10). Les mails sont seulement tracés dans les logs (`app.mail.enabled=false`) et la connexion de test sans Active Directory est activée pour les comptes listés dans `app.auth.test-login.comptes` (`MyAuthenticationProvider.estConnexionDeTest`). Ne jamais l'activer en production.
- Profil `local` (`application-local.properties`), utilisable seul : base PostgreSQL locale `ACHAT_APPROV_LOCAL` (utilisateur `postgres`, mot de passe : clé `local.datasource.password`), mails tracés dans les logs et connexion de test sans Active Directory (mêmes comptes que `dev`), pour travailler hors réseau AFG ; avec `dev,local`, on garde en plus `ResetDataController` ; la base est une copie de `ACHAT_APPROV_DEV` restaurée par `.claude/restaurer-base-locale.sh`. Sous macOS, lancer avec `.claude/run-dev.sh` (entrée `afg-dev-mac` de `.claude/launch.json`).
- Profil `test` (`application-test.properties`) : serveur de recette, base `ACHAT_APPROV_PREPROD` (mot de passe : `spring.datasource.password`), mails seulement tracés dans les logs, connexion de test sans Active Directory pour la même liste de comptes que le profil `dev` ; pas de `ResetDataController` (réservé au profil `dev`). Ne jamais l'activer en production.

## Évolutions du schéma de la base — important

`spring.jpa.hibernate.ddl-auto=${DDL_AUTO:validate}` : l'application ne crée ni ne modifie jamais de table ; une table ou une colonne manquante bloque le démarrage. Toute nouvelle entité, colonne ou vue a besoin d'un script SQL dans `scriptSQL/PROD/`, selon les règles de `scriptSQL/PROD/README.md` :

- numéro suivant + nom explicite (`NN_<sujet>.sql`), tout dans `BEGIN; … COMMIT;`, rejouable (`IF NOT EXISTS`, `CREATE OR REPLACE VIEW`) ;
- les tables du référentiel (utilisateur, poste, service, pdp, utilisateur_validateur, demande_compte) sont dans le schéma `referentiel` : toujours écrire `referentiel.<table>` en SQL ; côté Java, les entités concernées déclarent `@Table(schema = Referentiel.SCHEMA)`. Le schéma `referentiel` est partagé avec les applications sœurs AFG-process et afg-rh ; le schéma `process` appartient à AFG-process, le schéma `rh` à afg-rh ;
- **utilisateurs, postes et directions sont gérés dans afg-rh** (seule à les écrire, plan `afg-rh/docs/plan-centralisation-referentiel.md`) : côté achat, `Utilisateur`, `Service` et le libellé de `Poste` sont en lecture seule (`insertable/updatable = false`) ; ici ne se modifient que les rôles, les valideurs (`utilisateur_validateur`) et la direction d'un poste. Toute écriture d'identité passe par `Referentiel.refuserEcriture()` ;
- ajouter le script au tableau du README ; ne jamais modifier un script déjà passé sur une base suivie par Flyway (même un commentaire : somme de contrôle), en écrire un nouveau ;
- la série est jouée par **Flyway**, lancé à la main par `postgres` avant les déploiements (`.\mvnw -f scriptSQL/pom.xml flyway:info|migrate`, variables `FLYWAY_URL` / `_USER` / `_PASSWORD`), un seul historique pour les trois applis ; il n'est dans aucun WAR. Mode d'emploi : `scriptSQL/FLYWAY.md`.

Organisation de `scriptSQL/` (README à chaque niveau) : `copie-rh/` = script 13, hors Flyway (sur une copie de la base RH) ; `PROD/` = série numérotée de la base commune, seul historique du schéma pour les trois applis (13 à 16 : intégration d'afg-rh et reprise du référentiel ; 17 : rôles complémentaires) ; `ponctuel/` = scripts de données facultatifs, sur décision métier. Les anciens scripts ponctuels de PREPROD ont été supprimés le 02/12/2026 (historique Git). Base de développement et validation du schéma : `afg-rh/scriptSQL/DEV/`.

## Architecture

Package racine : `afg.achat.afgApprovAchat`, découpage classique `controller` → `service` → `repository` → `model`, en sous-packages par domaine (`demande`, `bonCommande`, `bonlivraison`, `stock`, `fournisseur`, `perdiem`, `paiement`, `utilisateur`, `util`). Vues Thymeleaf dans `src/main/resources/templates/<domaine>/`, fragments communs dans `templates/fragment/`, modèles de mails dans `templates/email/`.

Éléments transverses :

- **Circuit de validation des demandes** : `model/util/EtapeWorkflow` est la description unique du circuit (statut ↔ `StatutDemande`, libellé d'attente, rôle requis, étape suivante, préfixe des pièces jointes, badges). Circuit normal : BROUILLON → CREE → N1 (hiérarchie N+1) → Moyens Généraux → Contrôleur de gestion → DFC → SG → VALIDE ; les Moyens Généraux peuvent envoyer la demande à une étape de décision CODEP. `TypeDemande` peut seulement *raccourcir* le circuit. Les transitions et les contrôles de droits sont dans `service/workflow/WorkflowService` / `DroitsDecision` ; étendre l'enum plutôt que coder des statuts en dur ailleurs. Une demande validée que rien n'engage (bon de commande, sortie, paiement fait) peut être annulée par les M.G. CHECKER (`AnnulationDemandeService`, statut `ANNULEE`, distinct de `REFUSE`) ; un paiement direct s'annule jusqu'à son paiement : directement avant sa transmission, sinon sur confirmation de la Finance (`confirmerParFinance` / `refuserParFinance`), paiement bloqué en attendant ; toute nouvelle forme d'engagement doit y être contrôlée et verrouiller la demande (`verrouillerEtRelire`).
- **Demandes** en mère / filles : `DemandeMere` (en-tête) et ses lignes `DemandeFille` ; les bons de commande de même (`BonCommandeMere` et ses lignes). Les montants peuvent être en devise avec une contre-valeur en ariary (`DocumentEnDevise`, `Devise`, `MontantCalculator`).
- **Sécurité** : `configuration/WebSecurityConfig` (formulaire de connexion, règles d'URL) + `MyAuthenticationProvider` (Active Directory via `ActiveDirectory`, puis l'utilisateur doit exister dans `utilisateur`, être actif et avoir au moins un rôle : `USER` = accès minimal, sans rôle la connexion est refusée). Les autorités sont `ROLE_` + le nom du rôle en base. Les rôles sont regroupés dans `service/securite/GroupeRoles` ; constantes dans `Habilitations` (ADMIN, MAKER, CHECKER, RH…). Beaucoup de fonctions suivent le principe **maker / checker** : un MAKER saisit, un CHECKER du même service valide (ex. barème des per diem `BaremePerDiem`, bons de commande manuels). La règle des quatre yeux (le valideur n'est pas l'auteur, sauf ADMIN) est définie une seule fois dans `Habilitations` (`peutValiderDemandeDe`, `respecteQuatreYeux`, `estAuteur`, `estLaMemePersonne`) : ne pas recomparer des `getId()` d'utilisateurs dans les services. Le rôle `AUDIT` consulte toute l'application (sauf la configuration des mails) et n'écrit rien : l'ajouter méthode par méthode sur les lectures (`@GetMapping`), jamais sur une classe ni une écriture (`AccesAuditTest`) ; il ne se cumule qu'avec `USER` (`Habilitations.verifierCumulAudit`). Il extrait en Excel les listes filtrées et le dossier ZIP d'une demande (`ExtractionController`, `service/extraction`) : toute extraction passe par `remettre`, qui l'inscrit d'abord dans `journal_extraction` (ajout seulement), et réutilise la recherche de la page correspondante ; un filtre ajouté à une liste est à reporter dans son extraction. Menu Audit (`AuditController`, `service/audit`) : la piste d'audit réunit les historiques existants dans la vue `v_piste_audit` (tout nouvel historique est à y ajouter, par un nouveau script) ; les connexions, échecs et déconnexions vont dans `journal_connexion` (ajout seulement, `EcouteurConnexions`) ; chaque contrôle automatique est une constante de `ControleAudit` (une requête en lecture), réservé à AUDIT, car l'ADMIN en fait l'objet.
- **Sorties de stock** (bons de sortie) : chaque service sort ses articles, `service/securite/DomaineSortie` — l'IT pour les familles cochées « matériel informatique » (`famille.materiel_informatique`, écran Familles), les Moyens Généraux pour le reste ; une demande mixte est sortie par les deux. Ne jamais écrire un identifiant de famille dans le code.
- **Devises et taux** : le cours des devises (écran Devises) est fixé par la Finance (`FINANCE`, ADMIN ; lecture pour les Moyens Généraux). `PropositionCoursService` met à jour chaque matin le cours officiel (`devise.cours_ariary`) avec le cours lu sur la source, sans validation (historique : « Mise à jour automatique ») ; la Finance peut le corriger ensuite, et un cours qu'elle a saisi dans la journée n'est pas écrasé. Les colonnes `devise.cours_propose` ne sont plus alimentées. `CoursOfficielService` exige un cours validé récent (`devise.cours.validite-jours-ouvres`) et le fige à la validation M.G. (ou l'envoi au CODEP) d'une demande et à la soumission d'un bon de commande. Avant, le taux peut être inconnu (`null`) : tester `isTauxConnu()` avant toute conversion, ne jamais le remplacer par 1. Le taux copié sur une demande ou un bon de commande (`DocumentEnDevise`) est indicatif : circuit de validation et valorisation du stock. Le taux réel d'un paiement direct est saisi par la Finance au paiement (`PaiementDirectService.Reglement`, colonnes `paiement_direct.taux_change`, `montant_paye_ariary`). Le paiement des bons de commande par la Finance n'existe pas encore (`EcheancePaiement` non utilisée).
- **Mails** : `email/EmailSenderService` avec des modèles Thymeleaf ; mot de passe SMTP chiffré en AES (`PasswordCryptoUtil`, `MailCredentialService`). Les liens utilisent `app.base-url`.
- **Pièces jointes** : `upload/FileSystemStorageService`, stockées sous `./pieces` (`storage.location`).
- **Listes** : paginées avec des `Specification` Spring Data et `default_batch_fetch_size=50` pour éviter les requêtes N+1 ; recherche plein texte via Hibernate Search (`LuceneAnalysisConfig`, `LuceneIndexInitializer`).

## Documents de conception

`docs/` contient les plans en cours avec leur statut : lire celui qui concerne le domaine avant d'y travailler.

- `docs/plan-per-diem.md` — module per diem / ordre de mission (module à part avec son propre circuit RH → DRH → Contrôleur → SG, pas un nouveau `TypeDemande`) ; lots 0 et 1 faits.
- `docs/plan-interim.md` — intérim des validations (table `referentiel.interim`, droits calculés à chaque action, `service/interim/InterimService`) ; lots 0 à 4 faits : l'intérimaire décide au nom du titulaire, enregistré avec la décision. Demandes d'achat : `WorkflowService.calculerDroits` et `DemandesInterimService` (liste), à modifier ensemble. Bons de commande, missions et inventaires : règles communes dans `DroitDecision.calculer`, accès aux écrans par `AccesInterim`. afg-rh y recopie l'intérim d'un congé de directeur validé (`source = 'RH'`, `InterimReferentielService` d'afg-rh).
- `docs/plan-migration-referentiel.md` — schéma `referentiel` partagé entre cette application et AFG-process.
