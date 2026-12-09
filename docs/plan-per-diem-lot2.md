# Plan détaillé — Per diem, lot 2 : la mission, sa saisie et le calcul

> Statut : **codé le 30/11/2026** (étapes 1 à 6 et 8 du §8) ; script
> `scriptSQL/PROD/10_per_diem_missions.sql` **non exécuté** en PREPROD, `SchemaValidationTest`
> et recette (étape 7) à faire ensuite.
> Corrigé le 30/11/2026 : seul le RH MAKER saisit ; circuit RH MAKER → RH CHECKER (DRH) →
> Contrôleur de gestion → S.G., sans étape demandeur, N+1 ni « saisie RH ».
> Rédigé le 30/11/2026, à partir de `docs/plan-per-diem.md` (§4, §5, §6, §10, §11)
> et de l'état du code après les lots 0 et 1 (commit `9cb627c`) et des données PREPROD.

## 1. Périmètre

**Circuit de la mission** (plan général §4) : le collaborateur ne saisit rien.

```
BROUILLON ─▶ VALIDATION_DRH ─▶ VALIDATION_CG ─▶ VALIDATION_SG ─▶ EMISE
 RH MAKER      RH CHECKER         CONTROLEUR          SG
```

**Dans le lot 2**

- la table et l'entité `mission` (données de l'ordre de mission + calcul figé) ;
- la saisie par le **RH MAKER** : brouillon, modification, suppression, soumission au DRH
  (`BROUILLON` → `VALIDATION_DRH`) ;
- le calcul `nb_jours × taux journalier`, à partir du barème validé du lot 1 ;
- les contrôles du §10 du plan général (dates, chevauchement, per diem calculé pour soumettre) ;
- le lien poste → catégorie de personnel, pour proposer la catégorie ;
- les écrans « Mes missions » (consultation pour tous), « Saisie mission » (RH MAKER),
  « Fiche mission » (lecture seule, sans les décisions du circuit).

**Hors lot 2** (lot 3 et suivants) : décisions du DRH (approuver, refuser, renvoyer au RH MAKER),
du contrôleur de gestion et du S.G., `validation_mission`, mails, ajustement du montant par le
RH MAKER (motif), numéro d'OM, impression, paiement, pièces jointes.

**Livrable vérifiable** : la mission 093/26 (Antananarivo → Tuléar, aller le 25/10/2026,
retour le 27/10/2026) saisie par le RH MAKER puis soumise au DRH, avec **3 jours** et le montant
du barème (ex. cadre moyen, Madagascar : 3 × 150 000 = **450 000 MGA**).

## 2. Constats sur l'existant

| Constat | Conséquence pour le lot 2 |
|---|---|
| `BaremePerDiemService.tauxApplicable(idCategorie, idZone, date)` existe | le calcul l'utilise tel quel |
| Catégories en PREPROD : `DG_DGA_SG`, `CADRE_SUPERIEUR_CODIR`, `CADRE_MOYEN`, `NON_CADRE` (3 taux validés chacune) ; `CADRE` désactivée, sans taux | ne proposer que les catégories actives |
| Zones : `MADAGASCAR`, `AFRIQUE`, `HORS_AFRIQUE` | choix de la zone dans la saisie |
| Table `transport` : existe, **vide**, entité `Transport` utilisée nulle part | le script 10 insère les modes de transport (§4) |
| 92 postes, 148 utilisateurs, tous avec un poste ; certains libellés ont des espaces en fin (« Agent Logistique   ») | la fonction copiée sur la mission est nettoyée (`trim`) |
| `referentiel.poste` est **partagé avec AFG-process** | le lien poste → catégorie va dans une table de l'appli achat, pas dans `referentiel` (§3.3) |
| `/perdiem/**` est réservé à `ADMIN` / `RH` (`@PreAuthorize` sur `PerDiemController`) | les écrans des missions, consultables par tous, vont dans un contrôleur à part : `/mission/**` |
| `SchemaValidationTest` charge toutes les entités | rien à y ajouter : il suffit de le relancer après le script |
| Règle des quatre yeux centralisée dans `Habilitations` (`estAuteur`, `peutValiderDemandeDe` à plusieurs auteurs) | droits du brouillon via `estAuteur` ; au lot 3, le DRH ne valide ni une mission qu'il a saisie, ni la sienne (saisissant **et** missionnaire exclus) |

## 3. Modèle

### 3.1 `EtapeMission` (enum, `model/perdiem`)

Toutes les valeurs du circuit sont créées dès le lot 2, pour que la contrainte `CHECK` de la base
n'ait pas à changer au lot 3. Ce lot n'utilise que `BROUILLON` → `VALIDATION_DRH` ; un brouillon
abandonné est supprimé, il ne passe pas à `ANNULEE`. Au lot 3, un renvoi du DRH ramène la
mission en `BROUILLON`.

`BROUILLON`, `VALIDATION_DRH`, `VALIDATION_CG`, `VALIDATION_SG`, `EMISE`, `PAYEE`, `CLOTUREE`,
`REFUSEE`, `ANNULEE` — chacune avec son libellé, son badge et son icône, sur le modèle de
`EtapeWorkflow`. Les noms sont enregistrés en base : ne pas les renommer.

### 3.2 Entité `Mission` (table `mission`, schéma `public`)

| Champ | Colonne | Règle |
|---|---|---|
| `id` | `id_mission` serial | |
| `missionnaire` | `id_missionnaire` → `referentiel.utilisateur` | obligatoire, choisi par le RH MAKER |
| `fonctionMissionnaire` | `fonction_missionnaire` varchar(255) | **copiée** du poste à chaque enregistrement du brouillon, figée à la soumission |
| `categorie` | `id_categorie_personnel` → `categorie_personnel` | proposée depuis le poste (§3.3) ; le RH MAKER peut la changer |
| `saisiPar` | `id_saisi_par` → `referentiel.utilisateur` | le RH MAKER qui a saisi la mission |
| `villeDepart` | `ville_depart` varchar(100) | défaut « Antananarivo » |
| `destination` | `destination` varchar(255) | obligatoire, ex. « TULEAR, MADAGASCAR » |
| `zone` | `id_zone_mission` → `zone_mission` | obligatoire, zones actives |
| `objet` | `objet` text | obligatoire |
| `dateDepartAller`, `dateArriveeAller`, `dateDepartRetour`, `dateArriveeRetour` | 4 colonnes `date` | obligatoires ; pas d'heure en V1 (Q8) |
| `transport` | `id_transport` → `transport` | obligatoire |
| `centreBudgetaire` | `id_centre_budgetaire` → `centre_budgetaire` | facultatif au lot 2 ; exigé avant `VALIDATION_CG` (lot 3) |
| `bareme` | `id_bareme_per_diem` → `bareme_per_diem` | traçabilité du taux appliqué |
| `tauxJournalier`, `devise` | `taux_journalier` numeric(15,2), `id_devise` | **copiés** du barème |
| `nbJours` | `nb_jours` int | calculé (§5) |
| `montantPerDiem` | `montant_per_diem` numeric(15,2) | `nb_jours × taux_journalier` |
| `ajuste`, `motifAjustement` | `ajuste` boolean, `motif_ajustement` text | colonnes créées maintenant, utilisées au lot 3 |
| `statut` | `statut` varchar(20) + `CHECK` | `EtapeMission` |
| `dateCreation`, `dateSoumission` | timestamps | `dateSoumission` = soumission au DRH |

Méthodes du modèle : `estBrouillon()`, `estCalculee()`, `periode()` (départ aller → arrivée retour).
Le numéro d'OM (`numero_om`, `annee_om`, `sequence_om`) et `date_ordre` arrivent au lot 4
(`ADD COLUMN IF NOT EXISTS`).

### 3.3 Lien poste → catégorie : `PosteCategoriePersonnel`

Table `poste_categorie_personnel (id_poste PK → referentiel.poste, id_categorie_personnel)`,
dans le schéma `public` de l'appli achat. La catégorie de personnel ne sert qu'au per diem ;
ajouter une colonne à `referentiel.poste` toucherait le schéma partagé avec AFG-process
(cf. `docs/plan-migration-referentiel.md` : chaque application garde ses propres données métier).

## 4. Script `scriptSQL/PROD/10_per_diem_missions.sql`

Rejouable, dans `BEGIN; … COMMIT;`, sur le modèle de `08_per_diem_bareme.sql` :

1. `CREATE TABLE IF NOT EXISTS poste_categorie_personnel` ;
2. `CREATE TABLE IF NOT EXISTS mission` avec les FK du §3.2 (`referentiel.utilisateur`,
   `categorie_personnel`, `zone_mission`, `transport`, `devise`, `centre_budgetaire`,
   `bareme_per_diem`) et les contraintes :
   - `CHECK (statut IN (…toutes les valeurs de EtapeMission…))` ;
   - `CHECK (date_depart_aller <= date_arrivee_aller AND date_arrivee_aller <= date_depart_retour AND date_depart_retour <= date_arrivee_retour)` ;
   - `CHECK (nb_jours IS NULL OR nb_jours > 0)`, `CHECK (montant_per_diem IS NULL OR montant_per_diem >= 0)` ;
3. index : `(id_missionnaire, date_depart_aller, date_arrivee_retour)` pour le contrôle de
   chevauchement, `(statut)`, `(id_saisi_par)` ;
4. modes de transport, insérés s'ils manquent (`INSERT … WHERE NOT EXISTS`) : Avion, Voiture de
   service, Taxi-brousse, Bateau **[à confirmer avec la DRH]** ;
5. contrôles affichés en fin de script (nombre de lignes par table).

Puis : ligne 10 dans le tableau de `scriptSQL/PROD/README.md`, exécution en PREPROD **par
l'utilisateur** (l'appli ne crée rien, `ddl-auto=validate`), et
`.\mvnw test "-Dtest=SchemaValidationTest" "-Dschema.validation=true"`.

## 5. Règles métier (`service/perdiem`)

### 5.1 `CalculPerDiem` (classe sans dépendance, entièrement testable)

- `nbJours(depart, arrivee) = arrivee − depart + 1` (jours calendaires) ;
- `montant(nbJours, taux) = nbJours × taux`, en `BigDecimal`, arrondi à 2 décimales ;
- `joursOuvresAvant(aujourdhui, depart)` pour l'alerte de délai (Q10).

### 5.2 `MissionService`

| Méthode | Règle |
|---|---|
| `peutSaisir(auth)` | `Habilitations.peutCreer(auth, RH)` (RH + MAKER, ou admin) : seul profil qui saisit, soumet ou supprime une mission |
| `peutModifier(mission, u, auth)` | brouillon, `peutSaisir` **et** `Habilitations.estAuteur(u, mission.saisiPar)` |
| `peutConsulter(mission, u, auth)` | missionnaire, saisissant, rôle `RH` ou admin (brouillon : ses auteurs seulement) |
| `categorieProposee(missionnaire)` | catégorie active liée au poste, sinon `null` |
| `calculer(…)` | taux = `tauxApplicable(catégorie, zone, dateDepartAller)` ; copie barème, taux, devise ; `nbJours`, `montant` ; si catégorie ou taux absent : calcul vide, avec la raison |
| `enregistrerBrouillon(id, saisie, u, auth)` | réservé au RH MAKER, pour tout collaborateur ; contrôles §5.3 puis écriture ; catégorie du poste par défaut, modifiable ; fonction recopiée du poste ; calcul refait |
| `soumettre(id, u, auth)` | brouillon de l'auteur, saisie complète, **per diem calculé**, calcul refait et figé, `statut = VALIDATION_DRH`, `dateSoumission` |
| `supprimer(id, u, auth)` | brouillon de l'auteur uniquement (suppression réelle : aucun numéro ni historique) |
| `mesMissions(u)` / `toutes(filtres, page)` | missions dont on est missionnaire ou saisissant ; liste complète pour `RH` |

### 5.3 Contrôles (avant toute écriture, `IllegalArgumentException` avec message clair)

- champs obligatoires (missionnaire, destination, zone, objet, 4 dates, transport) ;
- ordre des dates (aussi garanti par le `CHECK` de la base) ;
- chevauchement : aucune autre mission du même missionnaire, hors `REFUSEE` / `ANNULEE`, dont la
  période `[départ aller ; arrivée retour]` recoupe celle-ci (requête dans `MissionRepo`) ;
- à la **soumission au DRH**, le per diem doit être calculé (catégorie renseignée et taux validé
  au barème pour la catégorie, la zone et la date de départ) : le DRH valide un montant, il n'y a
  plus d'étape RH après la soumission. Un brouillon peut être enregistré sans taux ;
- alerte **non bloquante** si le départ est à moins de 3 jours ouvrés (Q10).

## 6. Écrans (`MissionController`, `/mission/**`, consultation pour tout utilisateur connecté, saisie RH MAKER)

| URL | Écran | Contenu |
|---|---|---|
| `GET /mission/liste` | Mes missions | missions de l'utilisateur (missionnaire ou saisissant), statut en badge, bouton « Nouvelle mission » (RH MAKER) ; filtre « toutes » pour les RH ; pagination (`fragment/pagination`) |
| `GET /mission/saisie[?id=]` | Saisie mission | réservée au RH MAKER : missionnaire (recherche), fonction (lecture), catégorie (celle du poste par défaut, modifiable), ville de départ, destination, zone, objet, 4 dates, transport, imputation ; **aperçu du calcul** recalculé à chaque changement (`GET /mission/calcul` en JSON) ; boutons Enregistrer / Soumettre au DRH |
| `POST /mission/enregistrer`, `/mission/{id}/soumettre`, `/mission/{id}/supprimer` | actions (RH MAKER) | confirmations SweetAlert (`data-confirm` de `load_script`), anti double-soumission |
| `GET /mission/{id}` | Fiche mission | données, détail « 3 jours × 150 000 MGA = 450 000 MGA » avec la date d'effet du taux (et la contre-valeur en euro à l'étranger, comme sur le barème), statut, actions du brouillon |
| `perdiem/referentiels` (existant) | + bloc « Postes → catégorie » | les 92 postes, catégorie choisie par le RH MAKER, filtre « sans catégorie » |

Menu : entrée « Mes missions » visible de **tous** les utilisateurs, « Nouvelle mission » du RH
MAKER seulement (le groupe « Ressources humaines » actuel reste réservé aux RH).

## 7. Tests (JUnit 5 + Mockito, sans base)

- `CalculPerDiemTest` : 093/26 → 3 jours ; aller et retour le même jour → 1 jour ; montant
  `3 × 150 000 = 450 000` ; taux en XOF à l'étranger ; jours ouvrés (week-end exclu).
- `MissionServiceTest` :
  - seul le RH MAKER (ou l'administrateur) saisit, soumet ou supprime une mission, pour tout
    collaborateur ; ni le collaborateur, ni un RH seul, ni le DRH ne saisissent ;
  - catégorie proposée depuis le poste, modifiable par le RH MAKER ; fonction recopiée et nettoyée ;
  - dates dans le désordre refusées ; chevauchement refusé, sauf avec une mission refusée ou annulée ;
  - taux copié du barème applicable à la date de départ (et non à la date de saisie) ; un nouveau
    taux validé ensuite ne change pas une mission soumise ;
  - soumission : la mission passe en `VALIDATION_DRH` ; refusée sans per diem calculé ;
  - seul l'auteur modifie, soumet ou supprime le brouillon ; une mission soumise n'est plus modifiable.
- Après le script : `SchemaValidationTest` en PREPROD.

## 8. Ordre de réalisation

1. Script 10 + README → exécution en PREPROD (par l'utilisateur) ;
2. `EtapeMission`, `Mission`, `PosteCategoriePersonnel`, dépôts → `mvnw -o compile`, puis `SchemaValidationTest` ;
3. `CalculPerDiem` + tests ;
4. `MissionService` + tests ;
5. `MissionController` + gabarits liste / saisie / fiche + entrée de menu ;
6. bloc « Postes → catégorie » dans les référentiels ;
7. recette en PREPROD (profil dev, comptes de test) : saisie par un RH MAKER et soumission au DRH de la mission 093/26 ;
8. mise à jour de `docs/plan-per-diem.md` (statut du lot 2) et du README des scripts.

## 9. Décisions

| # | Question | Décision |
|---|---|---|
| L2-1 | Lien poste → catégorie : table `public.poste_categorie_personnel` ou colonne dans `referentiel.poste` ? | table dans `public` (ne pas toucher au schéma partagé) |
| L2-2 | Soumission possible sans catégorie ou sans taux ? | **non** : le DRH valide un montant ; le brouillon, lui, peut être enregistré sans taux |
| L2-3 | Liste des modes de transport | Avion, Voiture de service, Taxi-brousse, Bateau **[à confirmer avec la DRH]** |
| L2-4 | Imputation budgétaire | saisie par le RH MAKER, facultative au brouillon, exigée avant le contrôle de gestion (lot 3) |
| Q2 | Qui crée la mission ? (plan général) | **le RH MAKER seulement** (30/11/2026) ; le missionnaire consulte ses missions |
| Q3 | Validation du N+1 ? (plan général) | **non** (30/11/2026) : RH MAKER → DRH → CG → S.G. |
