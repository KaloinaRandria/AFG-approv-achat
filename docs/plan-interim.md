# Plan : intérim des validations

> Statut : **proposition**, rédigée le 23/12/2026. D1 à D4 validées le 23/12/2026 ;
> D5 validée le 24/12/2026 ; D6 et D7 à valider. Lot 1 codé le 24/12/2026 (script `33_interim.sql`, joué
> seulement sur la base locale `ACHAT_APPROV_LOCAL` ; DEV, PREPROD et PROD non). Lot 2 codé le 24/12/2026 :
> l'intérimaire décide des **demandes d'achat** ; circuit complet (CODEP compris) suivi sur une copie de la base
> locale avec un intérimaire à chaque étape. Lot 0 codé le 24/12/2026. Lot 3 codé le 24/12/2026
> (bons de commande, missions, inventaires ; script `34_interim_bc_missions.sql`, joué seulement sur la base locale),
> les trois circuits suivis dans l'application sur une copie de la base locale.
> Lot 4 codé le 24/12/2026 (dans afg-rh, sans script nouveau), suivi dans les deux applications sur une copie de la base locale.
> Les points marqués **[à confirmer]** renvoient aux décisions du § 9 ; la valeur indiquée est la
> recommandation retenue par défaut.

## 1. Objectif

Quand un valideur est absent, une personne désignée décide à sa place **pendant une période donnée** :

1. l'intérim est déclaré (titulaire, intérimaire, début, fin, motif), puis validé par une autre personne ;
2. pendant la période, l'intérimaire voit les dossiers en attente du titulaire, reçoit les mails et décide ;
3. l'historique indique « X, par intérim de Y » ;
4. à la date de fin, les droits s'arrêtent seuls.

Hors périmètre : la saisie (MAKER), les paiements de la Finance, l'administration et l'audit. Un
intérim ne transmet que des **droits de validation**.

## 2. Point de départ

### 2.1 AFG-PROCURE

Aucune gestion d'intérim. Une absence se règle à la main :

| Étape | Solution actuelle | Limite |
|---|---|---|
| N+1 | validateur assigné au demandeur (`utilisateur_validateur`) | à saisir collaborateur par collaborateur, sans date de fin |
| M.G., Contrôleur, D.F.C., S.G., CODEP | donner le rôle à une autre personne | sans date de fin ; les rôles sont lus à la connexion, donc l'ajout et le retrait attendent la connexion suivante |
| Toutes | passage forcé par l'ADMIN | saute les contrôles de l'étape (sauf le cours de la devise) et n'envoie aucun mail |

L'historique ne garde que la personne qui a décidé, pas celle qu'elle remplaçait.

### 2.2 afg-rh

La table `rh.interim` existe (titulaire, intérimaire, dates d'absence, statut), mais ne suffit pas :

- elle n'est remplie que pour un **directeur** (rôle 4) et un seul type de congé (type 1) ; une maladie
  ou une mission n'y figure pas ;
- elle désigne des `rh.collaborateur`, à relier à `referentiel.utilisateur` par `id_utilisateur`
  (vide pour un collaborateur sans mail) ;
- le login d'achat n'a aucun droit sur le schéma `rh`, par choix (script 14, données sensibles).

## 3. Choix d'architecture

### 3.1 Une table `referentiel.interim`, partagée

| Solution | Avis |
|---|---|
| Lire `rh.interim` depuis achat | **écartée** : ouvre le schéma `rh`, et ne couvre qu'une partie des absences |
| Table dans `public`, propre à achat | **écartée** : double saisie avec afg-rh, inutilisable par AFG-process |
| **Table `referentiel.interim`** | **retenue** : alimentée par les congés validés d'afg-rh et par une saisie dans achat ; AFG-process pourra la lire |

afg-rh reste seule à écrire l'identité. `referentiel.interim` devient, comme `utilisateur_validateur`,
une exception où achat écrit aussi. Chaque application ne modifie que ses lignes (colonne `source`).

### 3.2 Des droits calculés à chaque action, pas des rôles ajoutés

L'intérimaire **ne reçoit pas** les rôles du titulaire dans sa session. À chaque affichage et à chaque
décision, l'application cherche les titulaires qu'il remplace aujourd'hui. Conséquences :

- l'intérim commence, se termine ou se révoque sans reconnexion ;
- les écrans protégés par `@PreAuthorize` ne s'ouvrent pas par erreur : seuls les écrans de décision
  sont ouverts, un par un ;
- les droits viennent des rôles **du titulaire seul**. Un rôle composé (`MOYENS_GENERAUX+CHECKER`) doit
  être porté en entier par lui : on ne combine jamais un rôle du titulaire avec un rôle de l'intérimaire.

## 4. Règles

| # | Règle |
|---|---|
| R1 | Bornes incluses, heure de Madagascar (`Indian/Antananarivo`). Seul un intérim `VALIDE` donne des droits. |
| R2 | Un titulaire a **un seul** intérimaire à la fois. Une personne peut remplacer plusieurs titulaires. |
| R3 | Pas de chaîne : l'intérimaire de B, lui-même intérimaire de A, ne remplace pas A. |
| R4 | Rôles transmis : `MOYENS_GENERAUX+CHECKER`, `MOYENS_GENERAUX` (étape M.G. seulement), `CONTROLEUR`, `DFC`, `SG`, `DG`, `RH+CHECKER`, et la qualité de N+1 ou de validateur assigné. Jamais `ADMIN`, `MAKER`, `IT`, `FINANCE`, `AUDIT`. |
| R5 | Une personne `AUDIT` ne peut pas être intérimaire (`Habilitations.verifierCumulAudit`). Titulaire et intérimaire sont des comptes actifs et différents. |
| R6 | Quatre yeux : la décision est refusée si l'intérimaire **ou le titulaire** est auteur du dossier. L'exception ADMIN ne s'applique pas à une décision prise par intérim. |
| R7 | Une même personne ne décide pas de deux étapes d'une demande si l'une des deux est prise par intérim (D1). L'étape CODEP, enregistrée par les M.G., n'est pas comptée. |
| R8 | Le titulaire garde ses droits pendant son absence (D2). Le premier qui décide l'emporte ; le verrou existant (`verrouillerEtRelire`) empêche une double décision. |
| R9 | Le droit propre passe avant l'intérim : si l'intérimaire peut déjà décider en son nom, la décision est enregistrée en son nom. |
| R10 | S'il remplace plusieurs titulaires pour la même étape, il choisit au nom de qui il décide. |

**Cas à prévoir :** l'intérimaire est souvent un collaborateur du titulaire. Sa **propre** demande
attend alors le titulaire absent, et R6 lui interdit de la valider. Elle revient au titulaire, à un
validateur assigné ou, à défaut, au supérieur du titulaire (D3).

## 5. Modèle de données

### 5.1 `referentiel.interim`

| Colonne | Type | Rôle |
|---|---|---|
| `id_interim` | identité, clé primaire | |
| `id_titulaire`, `id_interimaire` | FK `referentiel.utilisateur` | différents (`CHECK`) |
| `date_debut`, `date_fin` | `date` | `date_fin >= date_debut` (`CHECK`) |
| `motif` | `varchar(255)` | |
| `statut` | `varchar(20)` | `EN_ATTENTE`, `VALIDE`, `REFUSE`, `REVOQUE` ; « à venir », « en cours » et « terminé » se déduisent des dates |
| `source` | `varchar(10)` | `RH` ou `ACHAT` |
| `id_interim_rh` | `integer`, unique, nullable | ligne `rh.interim` d'origine, sans FK (schémas séparés) |
| `id_saisi_par`, `date_saisie` | | nullables si `source = 'RH'` |
| `id_decide_par`, `date_decision`, `commentaire_decision` | | validation ou refus |
| `id_revoque_par`, `date_revocation`, `motif_revocation` | | fin anticipée |

- R2 est garantie par la base : contrainte d'exclusion sur le titulaire et la période, pour les lignes
  `VALIDE` (`int4range(id_titulaire, id_titulaire, '[]')` et `daterange(date_debut, date_fin, '[]')`,
  sans extension à installer).
- Une ligne n'est jamais supprimée. Le script 16 donne à achat la lecture seule sur les nouvelles tables
  de `referentiel` : accorder explicitement `INSERT` et `UPDATE` au login d'achat et retirer `DELETE`
  au login d'afg-rh.
- AFG-process garde la lecture seule.

### 5.2 Trace sur les décisions

Une colonne nullable vers `referentiel.utilisateur` : vide = décision en son nom.

| Table | Colonne |
|---|---|
| `validation_demande` | `id_titulaire` |
| `validation_mission` | `id_titulaire` |
| `bon_commande_mere` | `id_valide_mg_pour`, `id_valide_sg_pour`, `id_rejete_pour` |
| `inventaire_evenement` | `id_titulaire` |

### 5.3 Scripts

| Script | Contenu | Lot |
|---|---|---|
| `33_interim.sql` | `referentiel.interim`, droits, `validation_demande.id_titulaire`, `v_piste_audit` | 1 |
| `34_interim_bc_missions.sql` | colonnes des bons de commande, des missions et des inventaires, `v_piste_audit` | 3 |

Numéros à revérifier au moment du codage. Règles habituelles : `scriptSQL/PROD/README.md`,
puis `SchemaValidationTest`.

## 6. Code

### 6.1 Cœur : `service/interim/InterimService`

| Méthode | Rôle |
|---|---|
| `titulairesRemplacesPar(utilisateur)` | titulaires remplacés aujourd'hui |
| `interimaireDe(titulaire)` | intérimaire en cours, pour les mails et l'affichage |
| `avecInterimaires(destinataires)` | ajoute les intérimaires à une liste de mails, sans doublon |
| `declarer`, `valider`, `refuser`, `revoquer` | cycle de vie, quatre yeux compris |

La comparaison des personnes reste dans `Habilitations` : y ajouter la variante « par intérim » de la
règle des quatre yeux (R6), au lieu de l'écrire dans chaque service.

### 6.2 Demandes d'achat

| Où | Changement |
|---|---|
| `WorkflowService.calculerDroits` | droits propres d'abord, puis ceux de chaque titulaire remplacé |
| `DroitsDecision` | porte la qualité de la décision : en son nom, ou titulaire remplacé |
| `WorkflowService.aAccesDemande` | ouvre la fiche et les pièces jointes des demandes que le titulaire doit traiter |
| `approuver`, `rejeter`, `envoyerAuCodep` | revérifient l'intérim après le verrou et enregistrent le titulaire ; R7 |
| `ValidationDemandeService` | reçoit le titulaire pour l'historique |
| `DemandeController` (liste) | ajoute les demandes à traiter par intérim et un filtre « Par intérim » |
| `DemandeController` (fiche) | droits et prix visibles à l'étape remplacée ; choix du titulaire (R10) |
| `TableauDeBordService`, `HomeController`, `DashboardApiController` | comptent les dossiers à traiter par intérim |
| `ExtractionListeService` | reprend le nouveau filtre de la liste |

**Attention pour R7 :** `ValidationDemandeService.journaliser` enregistre aussi les simples modifications
(pièce jointe, priorité) avec la décision `APPROUVE`. La décision réelle d'une étape **franchie** est
sa dernière ligne `APPROUVE` ; les lignes de l'étape en cours ne sont que des modifications. Le contrôle d'audit `MEME_VALIDEUR` lit toutes ces lignes et peut donc signaler
quelqu'un qui a seulement ajouté une pièce : à corriger dans le même lot.

### 6.3 Mails

- `notifierCreation` (N+1 et validateurs assignés) et `passerALEtapeSuivante` (rôles) ajoutent
  l'intérimaire ; le titulaire reste destinataire. Le mail précise « par intérim de Y ».
- À la validation de l'intérim : mail au titulaire et à l'intérimaire.
- Le matin du premier jour : mail à l'intérimaire avec les dossiers **déjà en attente**. Tâche planifiée
  sur le modèle de `PropositionCoursService`, sans doublon en cas de redémarrage.

### 6.4 Écrans

- **Intérims** (menu Administration) : liste filtrable, déclaration, validation, révocation.
  Lecture ouverte à `AUDIT`, méthode par méthode (`AccesAuditTest`).
- **Mon intérim** : le titulaire déclare et révoque le sien.
- Bandeau pour l'intérimaire : « Vous remplacez Y jusqu'au JJ/MM/AAAA ».
- Fiche, frise et dossier ZIP : « X, par intérim de Y ».

### 6.5 Audit

- `v_piste_audit` : déclaration, validation, refus et révocation des intérims ; mention du titulaire sur
  les décisions.
- `ControleAudit.AUTO_DECISION` : ajouter le cas où le **titulaire** remplacé est l'auteur du dossier.
- Nouveau contrôle `INTERIM_HORS_PERIODE` : décision par intérim sans intérim valide à cette date.

### 6.6 Reprise depuis afg-rh

afg-rh recopie son intérim dans `referentiel.interim` (`source = 'RH'`), juste après la validation définitive
du congé (`InterimReferentielService.recopier`) :

| Événement dans afg-rh | Effet |
|---|---|
| congé validé (`ManagerController.definitive`) | création en `VALIDE` (D5), mail à l'intérimaire |
| congé validé par l'intérimaire lui-même | création en `EN_ATTENTE` : un valideur IT confirme (quatre yeux) |
| période déjà terminée | pas de recopie |
| titulaire ou intérimaire sans `id_utilisateur`, chevauchement, erreur technique | pas de recopie, avertissement au valideur et au service RH |

Avant sa validation, un congé n'a rien recopié ; après, afg-rh ne permet plus de le modifier, de le refuser ni de
l'annuler : il n'y a donc ni mise à jour ni révocation à recopier.

Un chevauchement avec un intérim saisi dans achat ne doit **pas** bloquer la validation du congé : la
recopie est ignorée et signalée. Dans achat, une ligne `RH` ne se modifie pas, mais peut être révoquée.

## 7. Qui déclare, qui valide (D4)

| Action | Qui |
|---|---|
| Déclarer | le titulaire pour lui-même, ou `IT` + `MAKER` pour une absence imprévue |
| Valider ou refuser | `IT` + `CHECKER`, comme les demandes de rôles ; ni le déclarant, ni le titulaire, ni l'intérimaire |
| Révoquer | le titulaire, `IT` + `CHECKER` ou `ADMIN`, avec effet immédiat |

## 8. Lots

| Lot | Contenu | Terminé quand |
|---|---|---|
| 0 | Mail aux M.G. CHECKER et à leurs intérimaires à l'envoi au CODEP (**fait** ; indépendant de l'intérim) | un envoi au CODEP trace un mail par destinataire |
| 1 | Table, `InterimService`, écrans de déclaration et de validation | un intérim se déclare, se valide et se révoque ; aucun droit n'est encore donné |
| 2 | Demandes d'achat : droits, liste, fiche, mails, tableau de bord, historique, audit | une demande suit tout le circuit avec un intérimaire à chaque étape |
| 3 | Bons de commande, missions et per diem, inventaires | mêmes règles sur ces circuits |
| 4 | Recopie depuis afg-rh | un congé de directeur validé crée l'intérim dans achat |

Les lots 1 et 2 se livrent ensemble en production : le lot 1 seul laisserait croire qu'un intérim est actif.
Le lot 3 peut suivre, ou être livré avec eux ; son script 34 passe alors après le 33.

### Précisions apportées par le lot 1

- L'administrateur garde son exception aux quatre yeux pour **valider** un intérim, comme partout ; le contrôle
  d'audit `AUTO_DECISION` le signale. R6 (pas d'exception) ne vise que les décisions prises **par** intérim.
- Un titulaire sans aucun droit de validation ne peut pas déclarer d'intérim. Le valideur voit les droits transmis.
- Avant décision, le déclarant peut aussi retirer sa déclaration (statut `REVOQUE`).
- Durée maximale (D6) : `interim.duree-max-jours`, 90 par défaut.

### Précisions apportées par le lot 2

- Droits : `WorkflowService.calculerDroits` (demande par demande) et `DemandesInterimService` (liste, tableau de
  bord, mail du premier jour) appliquent les mêmes règles : modifier les deux ensemble.
- L'écran envoie toujours la personne remplacée (`titulaireId`) ; sans elle, une décision par intérim est refusée.
- R7 : l'administrateur garde le passage forcé, en son nom ; `MEME_VALIDEUR` le signale. Ce contrôle ne compte plus
  que la dernière approbation de chaque étape franchie, sans les simples modifications.
- D3 : le supérieur du titulaire valide **en son nom**, seulement si le demandeur n'a aucun autre validateur
  assigné actif. La personne qui remplace ce supérieur n'a pas ce droit (pas de chaîne).
- L'intérimaire garde la lecture des demandes qu'il a décidées, après la fin de l'intérim.
- Mail du premier jour (`InterimRappelService`, 7 h, `interim.rappel.cron`) : le matin du début, ou à la validation
  si la période a déjà commencé. Si l'application est arrêtée à 7 h ce jour-là, il n'est pas envoyé.

### Précisions apportées par le lot 3

- Règles communes aux trois circuits : `DroitDecision.calculer` (droit propre d'abord, rôle entier porté par le
  titulaire, quatre yeux sur les deux personnes, D1). Les demandes d'achat gardent `WorkflowService.calculerDroits`.
- D1 pour un bon de commande : M.G. et S.G. Pour une mission : les étapes de rôles différents depuis la dernière
  soumission ; valider la mission puis son décompte de retour (même rôle, D.R.H.) reste possible. Un inventaire n'a
  qu'une étape.
- Rôles ajoutés : `RH+CHECKER` et `DG` (missions du S.G.). Ne se transmettent pas : saisies, paiements, annulations,
  transmission à la Finance, barème des per diem, comptes.
- Accès : un intérimaire sans rôle propre ouvre seulement les bons et les inventaires à décider, et ceux qu'il a
  décidés par intérim (`AccesInterim`, cité dans les `@PreAuthorize`).
- Bons de commande : aucun mail n'existe dans ce circuit ; l'intérimaire voit les bons sur son tableau de bord et,
  en nombre, dans le mail du premier jour. Missions et inventaires : il reçoit les mêmes mails que le titulaire.
- Ordre de mission validé par intérim : le document imprimé porte « par intérim de » sous le signataire.
- Audit : `AUTO_DECISION` et `INTERIM_HORS_PERIODE` couvrent les quatre domaines.

### Précisions apportées par le lot 4

- La recopie est faite hors de la transaction du congé, qu'elle ne bloque jamais. Elle passe par une requête native :
  afg-rh démarre même si le script 33 n'est pas passé (la recopie est alors signalée comme une erreur technique).
- Mail d'échec : `app.interim.destinataire` dans afg-rh, par défaut `app.repos-maladie.destinataire`. L'IT ne reçoit
  pas de mail ; il voit l'intérim repris dans l'écran Intérims (origine « Congé (afg-rh) »).
- Retour anticipé : mettre fin à l'intérim dans achat (titulaire, IT + CHECKER ou ADMIN).
- Seuls les congés des directeurs ont un intérimaire dans afg-rh. Les congés validés avant le déploiement ne sont pas
  repris : déclarer l'intérim dans achat. La durée maximale (D6) ne s'applique pas aux congés.
- Le mail du premier jour part aussi le lendemain matin de la validation, si le congé avait déjà commencé.
- Corrections du même jour : une personne qui a déjà décidé d'une autre étape ne reçoit plus le mail de l'étape
  suivante (`DroitDecision.sansDejaDecide`) ; la liste des bons « à valider » et le tableau de bord montrent
  exactement les bons que la personne peut décider (`BonCommandeManuelService.aDecider`), donc plus ses propres bons.

### Tests

- `InterimServiceTest` : premier et dernier jour, veille et lendemain, révocation, chevauchement, pas de chaîne.
- `WorkflowServiceTest` : intérimaire à chaque étape ; R6 (intérimaire demandeur, titulaire demandeur) ;
  R7 ; R9 ; rôle composé réparti entre deux personnes, refusé ; intérim terminé entre l'affichage et la décision.
- Lot 3 : `BonCommandeManuelServiceTest`, `MissionWorkflowServiceTest`, `InventaireInterimTest`, `VuesInterimTest` (fiches).
- Mails : destinataires sans doublon. `AccesAuditTest` : lecture seule sur les nouveaux écrans.
- Recette (profil `dev` ou `local`) : parcours complet avec deux comptes de test.

## 9. Décisions à prendre

| # | Question | Recommandation | Statut |
|---|---|---|---|
| D1 | L'intérimaire peut-il décider de deux étapes d'une même demande ? | **Non**. Le titulaire ou une autre personne ayant le rôle décide | **validée 23/12/2026** |
| D2 | Le titulaire garde-t-il ses droits pendant son absence ? | **Oui**, pour ne pas bloquer un dossier urgent | **validée 23/12/2026** |
| D3 | Qui valide la demande de l'intérimaire quand son N+1 est le titulaire absent ? | Validateur assigné, sinon supérieur du titulaire | **validée 23/12/2026** |
| D4 | Qui valide un intérim saisi dans achat ? | `IT` + `CHECKER` | **validée 23/12/2026** |
| D5 | Un congé validé dans afg-rh suffit-il à activer l'intérim dans achat ? | **Oui** (réalisé avec un mail à l'intérimaire, et au service RH en cas d'échec) | **validée 24/12/2026** |
| D6 | Durée maximale d'un intérim ? | 90 jours, paramétrable ; au-delà, en déclarer un nouveau | à valider |
| D7 | Faut-il un plafond de montant ? | **Pas dans cette version** ; à vérifier avec la politique de délégation de pouvoir, citée par les procédures d'achat | à valider |

Restent D6 (appliquée avec la valeur recommandée) et D7, qui ne bloquent aucun lot.
