# Plan détaillé — Per diem, lot 5 : paiement, régularisation au retour, annulation

> Statut : **codé le 30/11/2026** ; script `scriptSQL/PROD/12_per_diem_paiement_regularisation.sql`
> exécuté en PREPROD le 30/11/2026, schéma validé ; recette à faire.
> Rédigé à partir de `docs/plan-per-diem.md` (§6.4, §7, §11) et de l'état après les lots 2 à 4.
> Les points **[à confirmer]** sont repris au §6 avec la valeur retenue.

## 1. Circuit après l'émission de l'ordre de mission

```
EMISE ─▶ PAYEE ─┬─ décompte conforme ─────────────────────────────────────▶ CLOTUREE
Finance  RH MAKER│
(avance) (décompte)─ écart ─▶ REGULARISATION_DRH ─▶ SOLDE_A_REGLER ─────────▶ CLOTUREE
                                RH CHECKER (DRH)      Finance (complément
                                  │ renvoi             ou reversement)
                                  ▼
                                PAYEE

EMISE ou PAYEE ─ annulation (RH MAKER, motif) ─▶ ANNULEE (+ reversement de l'avance si elle était payée)
```

| Étape | Qui agit | Action | Suivante |
|---|---|---|---|
| `EMISE` | Finance (`FINANCE`) | paie l'avance (100 % du per diem, Q7) : mode, référence, date | `PAYEE` |
| `PAYEE` | RH MAKER | après le départ, saisit les dates réelles ; nb de jours réel × taux figé | `CLOTUREE` si conforme, sinon `REGULARISATION_DRH` |
| `REGULARISATION_DRH` | RH CHECKER (DRH) | approuve le décompte, ou le renvoie au RH MAKER | `SOLDE_A_REGLER` / `PAYEE` |
| `SOLDE_A_REGLER` | Finance | paie le complément (mission prolongée) ou enregistre le reversement du trop-perçu (écourtée) | `CLOTUREE` |

- Quatre yeux : personne n'agit sur sa propre mission ; le DRH ne valide pas un décompte qu'il a saisi.
- Annulation : RH MAKER, motif obligatoire, à `EMISE` ou `PAYEE`. Avance non payée → annulée ;
  avance payée → ligne de **reversement** à enregistrer par la Finance. Le numéro d'OM reste attribué ;
  l'OM n'est plus imprimable.
- Chaque action est journalisée dans `validation_mission` (nouvelles décisions `PAIEMENT`,
  `REGULARISATION`, `ANNULATION`) et prévient l'acteur suivant par mail.

## 2. Modèle

### 2.1 `paiement_mission` (option A du plan général §6.4)

| Colonne | Règle |
|---|---|
| `id_paiement_mission` | PK |
| `id_mission` | FK `mission` |
| `type` | `AVANCE`, `COMPLEMENT` (banque → missionnaire), `REVERSEMENT` (missionnaire → banque) |
| `montant`, `id_devise` | > 0, devise du per diem de la mission |
| `statut` | `A_REGLER`, `REGLE`, `ANNULE` |
| `date_creation` | |
| `mode_reglement`, `reference`, `date_reglement`, `id_regle_par`, `commentaire` | saisis par la Finance au règlement |

Une seule ligne `A_REGLER` par mission à la fois (index unique partiel).

### 2.2 Colonnes ajoutées à `mission`

`date_depart_reelle`, `date_retour_reelle`, `nb_jours_reels`, `montant_reel`
(= `nb_jours_reels × taux_journalier`), `id_regularise_par`, `date_regularisation` ;
`motif_annulation`, `id_annule_par`, `date_annulation`.

### 2.3 Statuts

`EtapeMission` gagne `REGULARISATION_DRH` et `SOLDE_A_REGLER` ; la contrainte `mission_statut_check`
du script 10 est remplacée (elle gardait aussi les anciens `SOUMISE` / `SAISIE_RH`, retirés).

## 3. Script `12_per_diem_paiement_regularisation.sql`

Table `paiement_mission`, colonnes de `mission`, contraintes de statut et de décision élargies,
**reprise** : une avance `A_REGLER` pour chaque mission `EMISE` qui n'en a pas (missions émises
avant le lot 5).

## 4. Écrans

- Fiche mission : **frise du circuit** (Saisie → DRH → Contrôle de gestion → S.G. → Avance → Décompte
  de retour → Clôture ; étapes faites avec l'acteur et la date, étape en cours avec l'action attendue,
  refus et annulation en rouge ; même rendu `.approval-stepper` que les demandes d'achat, `FriseMission`) ;
  bloc « Paiements » (lignes, règlement par la Finance), « Décompte de retour » (saisie RH MAKER,
  validation DRH), « Annuler la mission ».
- « Missions à valider » devient « Missions à traiter » : y figurent aussi les avances et soldes à
  régler (Finance), les décomptes à saisir (RH MAKER, missions parties) et à valider (DRH).
- Consultation des missions émises par la Finance (`FINANCE`, `FINANCE_CONSULT`).

## 5. Tests

`MissionReglementServiceTest` : avance payée → `PAYEE` ; décompte conforme → `CLOTUREE` ;
prolongation → complément ; écourtement → reversement ; validation et renvoi par le DRH ;
quatre yeux ; annulation avant / après paiement de l'avance ; droits Finance.

## 6. Décisions

| # | Question | Retenu |
|---|---|---|
| L5-1 | Avance | 100 % du per diem, créée à l'émission de l'OM (Q7) |
| L5-2 | Modes de règlement **[à confirmer avec la Finance]** | Virement, Chèque, Espèces, Mobile money |
| L5-3 | Validation du décompte | par le DRH seulement s'il y a un écart ; conforme → clôture directe |
| L5-4 | Annulation | RH MAKER, motif obligatoire, à `EMISE` ou `PAYEE` |
| L5-5 | Pièces jointes (rapport, attestation de présence) | hors lot 5 (lot 6 avec les pièces jointes des missions) |
