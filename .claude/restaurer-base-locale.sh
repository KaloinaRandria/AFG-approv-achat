#!/bin/sh
# Restaure une copie de ACHAT_APPROV_DEV dans la base locale ACHAT_APPROV_LOCAL (profil local).
#
# 1. Sur le réseau AFG (VPN ou poste Windows), faire le dump de la base de développement :
#      pg_dump -h 10.25.10.151 -U postgres -Fc -f ACHAT_APPROV_DEV.dump ACHAT_APPROV_DEV
# 2. Sur ce poste : sh .claude/restaurer-base-locale.sh chemin/vers/ACHAT_APPROV_DEV.dump
#
# Le mot de passe de postgres local est lu dans application-secret.properties
# (clé local.datasource.password). La base locale existante est remplacée.
set -e

DUMP="$1"
BASE=ACHAT_APPROV_LOCAL
PG_BIN=/Library/PostgreSQL/17/bin
SECRET="$(dirname "$0")/../src/main/resources/application-secret.properties"

if [ -z "$DUMP" ] || [ ! -f "$DUMP" ]; then
  echo "Usage : sh $0 chemin/vers/ACHAT_APPROV_DEV.dump" >&2
  exit 1
fi

PGPASSWORD="$(sed -n 's/^local\.datasource\.password=//p' "$SECRET")"
if [ -z "$PGPASSWORD" ]; then
  echo "Renseigner local.datasource.password dans $SECRET" >&2
  exit 1
fi
export PGPASSWORD PGHOST=localhost PGUSER=postgres

echo "Remplacement de la base locale $BASE…"
"$PG_BIN/dropdb" --if-exists "$BASE"
"$PG_BIN/createdb" -E UTF8 "$BASE"

echo "Restauration de $DUMP…"
# Sans propriétaires ni droits : les logins *_dev_app n'existent pas en local,
# l'application se connecte avec postgres.
"$PG_BIN/pg_restore" --no-owner --no-privileges -d "$BASE" "$DUMP" || \
  echo "pg_restore a signalé des avertissements (souvent sans gravité) : lire ci-dessus."

# Réglage de la base posé par scriptSQL/PROD/06, non inclus dans le dump
"$PG_BIN/psql" -d "$BASE" -v ON_ERROR_STOP=1 -qc \
  "ALTER DATABASE \"$BASE\" SET search_path = public, referentiel"

# Le mot de passe SMTP de la copie est chiffré avec la clé mail.encryption.key de DEV :
# indéchiffrable ici, il bloquerait le démarrage (MailCredentialService). Les mails sont
# coupés en local (app.mail.enabled=false) : on le désactive dans la copie locale seulement.
"$PG_BIN/psql" -d "$BASE" -v ON_ERROR_STOP=1 -qc \
  "UPDATE public.mail_password_history SET actif = false WHERE actif"

"$PG_BIN/psql" -d "$BASE" -Atc \
  "SELECT 'Utilisateurs actifs : ' || count(*) FROM referentiel.utilisateur WHERE actif"
echo "Base locale prête : sh .claude/run-dev.sh"
