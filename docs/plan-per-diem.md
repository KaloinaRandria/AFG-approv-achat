# Plan : demande de Per Diem et ordre de mission

> Statut : **proposition**, rédigée le 26/11/2026. Lots 0 et 1 codés le 26/11/2026
> (scripts `scriptSQL/PROD/08_per_diem_bareme.sql` et `09_per_diem_bareme_initial.sql` ; exécutés en PREPROD le 26/11/2026 avec une correction ponctuelle (`per_diem_correction_preprod.sql`, supprimée le 02/12/2026, historique Git), schéma validé ; PROD non).
> Lot 2 codé le 30/11/2026 (détail : `docs/plan-per-diem-lot2.md` ; script `10_per_diem_missions.sql` exécuté en PREPROD le 30/11/2026).
> Lots 3 et 4 codés le 30/11/2026 : circuit DRH → CG → S.G. (`MissionWorkflowService`, `validation_mission`,
> écran « Missions à valider », mails) et ordre de mission numéroté imprimable / PDF (`mission/ordre-mission.html`) ;
> script `11_per_diem_circuit_ordre_mission.sql` exécuté en PREPROD le 30/11/2026, schéma validé.
> Lot 5 codé le 30/11/2026 (détail : `docs/plan-per-diem-lot5.md`) : paiement de l'avance par la Finance,
> décompte de retour (complément / reversement validé par le DRH), annulation, liste « Missions à traiter »,
> frise du circuit sur la fiche ; script `12_per_diem_paiement_regularisation.sql` exécuté en PREPROD le 30/11/2026, schéma validé.
> Les points marqués **[à confirmer]** reprennent
> les questions ouvertes du §9 ; la valeur indiquée est la recommandation retenue par défaut.
> Modèle de référence : ordre de mission n° 093/26 (mission à Tuléar, 25 au 27/10/2026).

## 1. Objectif

Gérer dans l'application, de bout en bout, une mission d'un collaborateur :

1. saisie de la mission par le **RH MAKER** (missionnaire, destination, objet, itinéraire, transport) ;
   le collaborateur ne saisit rien, il consulte ses missions ;
2. calcul du per diem à partir d'un **barème** et du **nombre de jours** (taux journalier ; l'hébergement est payé par la banque) ;
3. circuit de validation **RH MAKER (saisie) → RH CHECKER (DRH) → Contrôleur de gestion → S.G.** ;
4. émission de l'**ordre de mission** numéroté `NNN/AA` (ex. `093/26`), imprimable ;
5. paiement du per diem par la Finance, puis régularisation au retour.

## 2. Choix d'architecture

### 2.1 Module à part, pas un nouveau `TypeDemande`

Le circuit des demandes d'achat (`EtapeWorkflow`) est un circuit fixe
N+1 → Moyens Généraux → Contrôleur → D.F.C. → S.G., que `TypeDemande` peut seulement
**raccourcir**. Le per diem a besoin :

- d'étapes absentes du circuit achat (RH, DRH) ;
- d'une étape où l'on **saisit** une donnée (le montant), pas seulement où l'on approuve ;
- de données propres (itinéraire, nombre de jours, barème, numéro d'OM) sans rapport avec `DemandeMere`
  (articles, bon de commande, stock).

On crée donc un module `perdiem` avec ses propres entités et son propre enum d'étapes,
**sur le même modèle** que l'existant :

| Existant (achat) | Équivalent per diem |
|---|---|
| `EtapeWorkflow` | `EtapeMission` |
| `ValidationDemande` | `ValidationMission` |
| `DemandePieceJointe` | `MissionPieceJointe` |
| `PaiementDirect` | `PaiementMission` (ou réutilisation, cf. §6) |
| `compteur_bc` + `IdGenerator` | `compteur_ordre_mission` |
| `bon-commande-fiche.html` (+ `@media print`) | `ordre-mission-impression.html` |

Ce qui est réutilisé tel quel : `Utilisateur`, `Poste`, `Service` (direction), `Devise`,
`CentreBudgetaire` / ligne budgétaire, `EmailSenderService`, `Transport`.

### 2.2 Application cible **[à confirmer]**

Par défaut : **appli achat** (ce dépôt). Elle porte déjà le référentiel utilisateurs, la Finance,
les devises, les lignes budgétaires et les mails. Si le per diem doit aller dans **AFG-process**,
le modèle ci-dessous reste valable ; seuls les schémas (`process` au lieu de `public`) et le login
applicatif changent.

## 3. Rôles

Logique des rôles génériques déjà en place (`roles_maker_checker_generiques.sql`) : le domaine vient
du rôle métier, l'action vient de MAKER / CHECKER.

| Rôles portés | Profil | Peut |
|---|---|---|
| (aucun rôle particulier) | Collaborateur / missionnaire | consulter ses missions ; **ne saisit rien** |
| `RH` + `MAKER` | Gestionnaire RH | **seul à saisir** : crée la mission (pour tout collaborateur), applique le barème, ajuste le per diem, soumet au DRH, corrige une mission renvoyée ; propose les taux du barème |
| `RH` + `CHECKER` | DRH | valider, refuser ou renvoyer au RH MAKER ; valider les modifications du barème |
| `CONTROLEUR` | Contrôleur de gestion | valider (contrôle budgétaire), refuser |
| `SG` | Secrétaire Général | valider (émission de l'OM), refuser |
| `DG` | Directeur Général | valider (émission de l'OM), refuser, **seulement les missions dont le S.G. est le missionnaire** (script `26_role_dg.sql`) |
| `FINANCE` | Finance | marquer l'avance et le solde comme payés |
| `RH` (seul) | Consultation RH | consulter toutes les missions, tableau de bord |

Règles maker / checker : le DRH qui valide ne peut pas être la personne qui a saisi le montant,
ni le missionnaire lui-même (même contrôle que pour `DemandeCompte`).

Script : le rôle `RH` est inséré par `scriptSQL/PROD/08_per_diem_bareme.sql` (rejouable).

## 4. Circuit de validation

Le collaborateur ne saisit rien et ne valide rien : il n'y a ni étape « demandeur » ni étape N+1.

```
BROUILLON ─▶ VALIDATION_DRH ─▶ VALIDATION_CG ─▶ VALIDATION_SG ─▶ EMISE ─▶ PAYEE ─▶ CLOTUREE
 RH MAKER      RH CHECKER         CONTROLEUR          SG                  Finance   (régularisation)
 (saisie)        │
    ▲            │ renvoi pour correction
    └────────────┘
REFUSEE : à toute étape de validation (DRH, CG, S.G.), commentaire obligatoire
```

| Étape | Qui agit | Action | Suivante |
|---|---|---|---|
| `BROUILLON` | RH MAKER | saisit la mission, applique le barème, ajuste le per diem (motif obligatoire), soumet | `VALIDATION_DRH` |
| `VALIDATION_DRH` | RH CHECKER (DRH) | approuve / refuse / **renvoie au RH MAKER** | `VALIDATION_CG` |
| `VALIDATION_CG` | CONTROLEUR | contrôle budgétaire (imputation), approuve / refuse | `VALIDATION_SG` |
| `VALIDATION_SG` | SG (DG si le missionnaire est le S.G.) | approuve / refuse | `EMISE` (numéro attribué, OM imprimable) |
| `EMISE` | Finance | paie l'avance | `PAYEE` |
| `PAYEE` | RH MAKER | saisit le décompte réel au retour (cf. §7) | `CLOTUREE` |

- « Renvoyer » (DRH → RH MAKER) n'est pas un refus : la mission revient en `BROUILLON` avec un
  commentaire, le RH MAKER la corrige et la soumet de nouveau.
- Quatre yeux : le DRH ne valide ni une mission qu'il a saisie, ni sa propre mission (missionnaire).
- Chaque action crée une ligne `validation_mission` (étape, décision, acteur, date, commentaire) :
  c'est l'historique affiché sur la fiche.
- Mail au(x) acteur(s) de l'étape suivante, au RH MAKER en cas de renvoi, et au missionnaire à
  l'émission / au refus (`EmailSenderService` + gabarits Thymeleaf dans `templates/email`).

## 5. Modèle de données

### 5.1 `mission` (la demande et l'ordre de mission)

| Colonne | Type | Remarque |
|---|---|---|
| `id_mission` | serial PK | |
| `numero_om` | varchar(10), unique, null | `093/26`, attribué à l'étape S.G. |
| `annee_om` / `sequence_om` | int, int | pour trier et contrôler l'unicité (`UNIQUE(annee_om, sequence_om)`) |
| `id_missionnaire` | FK `utilisateur` | |
| `fonction_missionnaire` | varchar | **copiée** à la création (le poste peut changer ensuite ; l'OM doit rester fidèle) |
| `id_categorie_personnel` | FK `categorie_personnel` | déduite du poste, modifiable par le RH |
| `id_saisi_par` | FK `utilisateur` | le RH MAKER qui a saisi la mission |
| `ville_depart` | varchar | défaut « Antananarivo » |
| `destination` | varchar | ex. « TULEAR, MADAGASCAR » |
| `id_zone` | FK `zone_mission` | détermine la ligne du barème |
| `objet` | text | « Mission d'aménagement de l'agence de Tuléar » |
| `date_depart_aller` / `date_arrivee_aller` | date (+ heure optionnelle) | |
| `date_depart_retour` / `date_arrivee_retour` | date (+ heure optionnelle) | |
| `id_transport` | FK `transport` | avion, voiture de service, taxi-brousse… (table existante) |
| `nb_jours` | int | calculé, figé à la soumission au DRH, ajustable par le RH MAKER (cf. §5.4) |
| `montant_per_diem` | numeric | total figé (somme des lignes §5.4) |
| `id_devise` | FK `devise` | MGA par défaut |
| `id_centre_budgetaire` / ligne budgétaire | FK | imputation, contrôlée par le CG |
| `statut` | varchar (enum `EtapeMission`) | |
| `date_ordre` | date | date « Antananarivo, le … » imprimée, = date de validation S.G. |
| `date_creation`, `date_soumission` | timestamp | |

### 5.2 `bareme_per_diem` (versionné)

| Colonne | Remarque |
|---|---|
| `id_bareme` | PK |
| `id_categorie_personnel` | DG / DGA / SG, Cadre supérieur (CODIR), Cadre moyen, Non cadre |
| `id_zone` | Madagascar, Afrique, Hors Afrique (y c. Afrique du Nord, océan Indien, Afrique du Sud) |
| `montant`, `id_devise` | **par jour** : repas + déplacements locaux (l'hébergement est payé par la banque) |
| `date_effet`, `date_fin` | `date_fin` null = en vigueur |
| `statut` | `PROPOSE` → `VALIDE` (RH MAKER propose, DRH valide) |

Règle : la ligne applicable est celle dont `date_effet ≤ date de départ < date_fin`. On ne modifie
jamais une ligne validée ; on la clôt (`date_fin`) et on en crée une nouvelle. Les missions
déjà calculées gardent leur montant (§5.4).

Tables de référence : `categorie_personnel` (code, libellé, ordre, actif) et `zone_mission`
(code, libellé, étranger, ordre, actif). Lien `poste → categorie_personnel` pour proposer la
catégorie automatiquement (lot 2).

Barème en vigueur (grille DRH, chargée par `scriptSQL/PROD/09_per_diem_bareme_initial.sql`,
date d'effet 01/01/2026) :

| Catégorie | Madagascar | Afrique | Hors Afrique |
|---|---|---|---|
| DG / DGA / SG | 180 000 MGA | 90 000 XOF (≈ 137,20 €) | 110 000 XOF (≈ 167,69 €) |
| Cadre supérieur (CODIR) | 150 000 MGA | 75 000 XOF (≈ 114,34 €) | 90 000 XOF (≈ 137,20 €) |
| Cadre moyen (chef de service ou de département) | 150 000 MGA | 60 000 XOF (≈ 91,47 €) | 80 000 XOF (≈ 121,96 €) |
| Non cadre | 110 000 MGA | 50 000 XOF (≈ 76,22 €) | 75 000 XOF (≈ 114,34 €) |

À Madagascar, la grille ne distingue que « Cadres » : même taux pour CODIR et cadre moyen.
À l'étranger, le taux est enregistré en franc CFA ; l'écran affiche la contre-valeur en euro
(parité fixe 655,957) au cours enregistré des devises.

### 5.3 `mission_etape` (itinéraire multi-villes, optionnel en V1)

Une ligne par tronçon (ville départ, ville arrivée, date, transport). En V1, les quatre dates
de `mission` suffisent pour le modèle 093/26 ; la table permet ensuite Tana → Tuléar →
Fianarantsoa → Tana sans changer le reste.

### 5.4 Calcul figé sur la mission

Un seul taux par jour : pas de table de lignes, le détail tient dans `mission`.

| Colonne | Remarque |
|---|---|
| `id_bareme_per_diem` | traçabilité du taux appliqué |
| `taux_journalier`, `id_devise` | **copiés** du barème au moment du calcul |
| `nb_jours` | calculé (§6.1), ajustable |
| `montant_per_diem` | nb de jours × taux journalier |
| `ajuste` / `motif_ajustement` | si le RH MAKER a modifié la valeur proposée |

### 5.5 Autres tables

- `validation_mission` : id, id_mission, étape, décision (`APPROUVE`, `REFUSE`, `RENVOYE`),
  acteur, date, commentaire.
- `mission_piece_jointe` : billets, réservation d'hôtel, rapport de mission, attestation de présence.
- `compteur_ordre_mission(annee, dernier_numero)` : même mécanisme que `compteur_bc`
  (verrou + incrément dans la transaction de validation S.G.).
- `paiement_mission` : cf. §6.

## 6. Calculs

### 6.1 Nombre de jours

- `nb_jours = date_arrivee_retour − date_depart_aller + 1`
- Exemple 093/26 : départ 25/10, retour 27/10 → **3 jours**.
- Option **[à confirmer]** : demi-journée selon les heures de départ / retour. Non retenu en V1
  sauf si la note RH le prévoit.

### 6.2 Montant

Taux applicable : celui de la catégorie et de la zone de la mission, à la date de départ.
`montant_per_diem = nb_jours × taux journalier`, dans la devise du barème (MGA à Madagascar,
XOF à l'étranger, avec la contre-valeur en euro). L'hébergement est payé directement par la
banque et ne fait pas partie du per diem. Le RH MAKER peut ajuster le nombre de jours ou le
montant avec un motif obligatoire, visible du DRH.

### 6.3 Numéro d'ordre de mission

- Attribué **à la validation S.G.** **[à confirmer]** : pas de trou dans la numérotation quand une
  mission est refusée.
- Format `String.format("%03d/%02d", sequence, annee % 100)` → `093/26`. Repart à 001 au 1er janvier
  (année de la date de validation S.G.).
- Décision du 30/11/2026 : la numérotation de l'application **repart à 001** (`001/26`), sans
  reprendre la numérotation papier (ex. 093/26) ; `compteur_ordre_mission` démarre vide.
- Le prochain numéro de l'année se règle à l'écran « Numérotation des documents » (menu Paramétrage
  des opérations ; ADMIN, RH + MAKER), sans revenir sur un numéro déjà attribué.

### 6.4 Paiement

Deux options :

- **A (recommandée)** : table `paiement_mission` dédiée, calquée sur `PaiementDirect`
  (`A_TRANSMETTRE` → `TRANSMIS` → `PAYE`, payé par, date, mode de paiement, référence), avec deux
  lignes possibles : **avance** et **solde / reversement** (cf. §7).
- B : rendre `PaiementDirect.demande` nullable et ajouter `id_mission`. Moins de code, mais mélange
  deux circuits dans la même table.

## 7. Régularisation au retour

Après la mission, le RH MAKER saisit les dates réelles de retour (ou la confirmation qu'elles sont
inchangées) et joint le rapport / l'attestation de présence :

- mission conforme → `CLOTUREE`, aucun mouvement ;
- mission **prolongée** → complément calculé avec le même barème, validé par le DRH, payé par la Finance ;
- mission **écourtée ou annulée** → trop-perçu à reverser, suivi jusqu'au remboursement.

Une mission **annulée avant le départ** passe à `ANNULEE` ; son numéro d'OM reste attribué
(traçabilité) et l'avance éventuelle est à reverser.

## 8. Écrans

| Écran | Accès | Contenu |
|---|---|---|
| Mes missions | tous | liste ; bouton « Nouvelle mission » pour le RH MAKER |
| Saisie mission | RH MAKER | missionnaire (recherche), destination, zone, objet, 4 dates, transport, imputation |
| Fiche mission | acteurs + missionnaire | données, détail du calcul, frise du circuit, historique, pièces jointes, boutons de l'étape en cours |
| Missions à valider | DRH, CG, SG (Finance au lot 5) | missions en attente d'une décision de l'utilisateur connecté (`/mission/liste?vue=a_traiter`) ; sur la fiche : approuver, refuser, renvoyer au RH (DRH), imputation budgétaire (CG), historique du circuit |
| Ordre de mission (impression) | acteurs + missionnaire, une fois `EMISE` | reproduction du modèle 093/26 (`/mission/{id}/ordre-mission`) : logo, « Antananarivo, le … » (date de validation S.G.), cadre « ORDRE DE MISSION N° … », civilité + nom + fonction, destination, objet, 4 dates, transport, mentions, signataire S.G., pied de page légal ; page A4, bouton « Imprimer / Enregistrer en PDF » |
| Barème | RH (consultation), RH MAKER (proposition), RH CHECKER (validation) | grille catégorie × zone (taux par jour, contre-valeur €), historique des versions |
| Référentiels | RH MAKER | catégories de personnel, zones, lien poste → catégorie |
| Tableau de bord RH | RH, CG, SG | missions en cours, coût par direction / mois / zone |

**Signature de l'OM [à confirmer]** : codé au lot 4 : nom du S.G. qui a validé + mention « Validé
électroniquement le … » + « Secrétaire Général ». Restent possibles : QR code renvoyant à la fiche
(vérification d'authenticité), signature / cachet scanné (image stockée, affichée seulement quand le
statut est `EMISE`).

## 9. Questions ouvertes

| # | Question | Défaut retenu dans ce plan |
|---|---|---|
| Q1 | Appli achat ou AFG-process ? | Appli achat |
| Q2 | Qui crée la mission ? | **Le RH MAKER seulement** (décision du 30/11/2026) |
| Q3 | Validation du N+1 avant le RH ? | **Non** (décision du 30/11/2026) : circuit RH MAKER → DRH → CG → S.G. |
| Q4 | Quand attribuer le numéro d'OM ? | À la validation S.G. |
| Q5 | Grille du barème (catégories × zones × montants) | À fournir par la DRH |
| Q6 | Signature de l'OM | Mention électronique + QR code |
| Q7 | Avance : 100 % ou un pourcentage ? | 100 % avant le départ, régularisation au retour |
| Q8 | Demi-journées selon les heures ? | Non en V1 |
| Q9 | Plusieurs missionnaires pour une même mission ? | V2 : une mission « groupe » génère un OM par personne |
| Q10 | Délai minimal de soumission avant le départ ? | Alerte (non bloquante) à moins de 3 jours ouvrés |

## 10. Contrôles

- date de retour ≥ date de départ ; dates cohérentes entre aller et retour ;
- pas de chevauchement avec une autre mission non refusée du même missionnaire ;
- un per diem calculé (taux `VALIDE` pour la catégorie, la zone et la date de départ) est exigé pour soumettre au DRH, sinon soumission bloquée avec un message clair ;
- séparation des tâches : le DRH ne valide ni sa propre mission, ni un montant qu'il a lui-même saisi ;
- le CG voit le disponible de la ligne budgétaire imputée (si l'information existe déjà côté achat).

## 11. Livraison par lots

| Lot | Contenu | Livrable vérifiable |
|---|---|---|
| **0** | Rôle `RH` (script rejouable + PROD), menu « Missions » visible selon les rôles | un utilisateur RH voit le menu |
| **1** | Référentiels : `categorie_personnel`, `zone_mission`, `bareme_per_diem` versionné + écrans barème (maker / checker) | barème saisi et validé en PREPROD |
| **2** | `mission` + saisie par le RH MAKER + brouillon / soumission au DRH + calcul jours × taux journalier (figé sur la mission) | une mission calculée comme l'exemple 093/26, soumise au DRH |
| **3** | Validations DRH → CG → S.G. (`validation_mission`, renvoi au RH MAKER, refus) + écrans « à traiter » + mails | une mission va de la soumission à `EMISE` |
| **4** | Numérotation `compteur_ordre_mission` + gabarit d'impression de l'OM (modèle fourni) | OM `001/26` imprimé, conforme au modèle |
| **5** | Paiement (avance) par la Finance + régularisation au retour + annulation | mission `CLOTUREE` |
| **6** | Tableau de bord RH, itinéraire multi-villes, missions groupées | — |

Pour chaque lot touchant la base : script SQL numéroté dans `scriptSQL/PROD/`
(base de dev, puis PREPROD, puis PROD), à cause de `ddl-auto=validate` ; ajout des nouvelles entités à `SchemaValidationTest`.

## 12. Hors périmètre (V1)

- réservation des billets / de l'hôtel dans l'application ;
- remboursement des frais réels sur justificatifs (notes de frais) : à traiter, si besoin, en demande « Autre » existante ;
- intégration comptable automatique.
