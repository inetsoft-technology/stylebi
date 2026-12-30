#!/usr/bin/env bash
#
# This file is part of StyleBI.
# Copyright (C) 2024  InetSoft Technology
#
# This program is free software: you can redistribute it and/or modify
# it under the terms of the GNU Affero General Public License as published by
# the Free Software Foundation, either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
# GNU Affero General Public License for more details.
#
# You should have received a copy of the GNU Affero General Public License
# along with this program.  If not, see <https://www.gnu.org/licenses/>.
#

# Creates the certificate authority (CA) that the nodes of a StyleBI cluster use for TLS. It only
# needs a JDK: the openssl version of the image writes keys that cannot be used in FIPS mode.
#
# Maven filters this file, so do not use brace expansion with a name that Maven could resolve.

set -euo pipefail
umask 077
# with it, cd could open another directory than mkdir created
unset CDPATH

usage() {
  cat <<'USAGE'
Usage: create-cluster-ca.sh <output-dir> [--days <days>] [--subject <dn>]

Creates the certificate authority (CA) of a StyleBI cluster in <output-dir>:
  cluster-ca.crt       the certificate
  cluster-ca.key       the encrypted private key
  cluster-ca.password  the password of the private key
Existing files are never changed.

Options:
  --days <days>    the validity of the certificate, default 3650
  --subject <dn>   the subject of the certificate, it must contain a CN,
                   default "CN=StyleBI Cluster CA, O=StyleBI"
USAGE
}

usage_error() {
  echo "ERROR: $1" >&2
  usage >&2
  exit 2
}

fail() {
  echo "ERROR: $1" >&2
  exit 1
}

dir=
days=3650
subject="CN=StyleBI Cluster CA, O=StyleBI"

while [ $# -gt 0 ]
do
  case "$1" in
    --days)
      [ $# -gt 1 ] || usage_error "--days needs a value"
      days=$2
      shift 2
      ;;
    --subject)
      [ $# -gt 1 ] || usage_error "--subject needs a value"
      subject=$2
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    -*)
      usage_error "Unknown option $1"
      ;;
    *)
      [ -z "$dir" ] || usage_error "Only one output directory is allowed"
      [ -n "$1" ] || usage_error "The output directory is empty"
      dir=$1
      shift
      ;;
  esac
done

[ -n "$dir" ] || usage_error "The output directory is missing"
[[ "$days" =~ ^[1-9][0-9]{0,4}$ ]] || usage_error "The number of days must be from 1 to 99999"
no_cn="The subject must contain a CN, for example \"CN=StyleBI Cluster CA, O=StyleBI\""
# A quick check that also accepts a CN inside another value, like O="Foo, CN=bar". EncryptCaKey.java
# checks the subject of the certificate.
[[ "$subject" =~ (^|,)[[:space:]]*[Cc][Nn]=[[:space:]]*[^,[:space:]] ]] || usage_error "$no_cn"

bin="$(cd "$(dirname "$0")" && pwd)"
java=java
keytool=keytool

if [ -n "${JAVA_HOME:-}" ]
then
  java="$JAVA_HOME/bin/java"
  keytool="$JAVA_HOME/bin/keytool"
fi

mkdir -p "$dir" || fail "The directory $dir could not be created"
cd "$dir" || fail "The directory $dir could not be opened"
# relative file names from here on

# One run at a time. The lock is released when the process ends. Some network file systems have no
# locks; the exclusive creation of the password file below still keeps two runs from mixing files.
locked=

if command -v flock > /dev/null
then
  exec 9< .

  if flock 9 2> /dev/null
  then
    locked=true
  fi
fi

present=
missing=

for file in cluster-ca.crt cluster-ca.key cluster-ca.password
do
  if [ -f $file ] && [ -s $file ]
  then
    present="$present $file"
  elif [ -e $file ] || [ -L $file ]
  then
    present="$present $file"
    missing="$missing $file(empty)"
  else
    missing="$missing $file"
  fi
done

if [ -z "$missing" ]
then
  echo "The cluster CA in $dir exists and is kept"
  exit 0
fi

if [ -n "$present" ]
then
  echo "ERROR: The cluster CA in $dir is incomplete, nothing was changed" >&2
  echo "  found:  $present" >&2
  echo "  missing:$missing" >&2
  echo "Restore the missing files. If no cluster node has used this CA, delete the files that" >&2
  echo "were found and run this command again to create a new CA." >&2
  exit 1
fi

work=
claimed=
complete=

cleanup() {
  if [ -n "$work" ]
  then
    rm -rf "$work"
  fi

  # only the files of this run: it created the password file, so no other run writes here
  if [ -n "$claimed" ] && [ -z "$complete" ]
  then
    rm -f cluster-ca.crt cluster-ca.key cluster-ca.password
  fi
}

trap cleanup EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM

if [ -n "$locked" ]
then
  # left by a run that was killed
  rm -rf .cluster-ca.tmp.*
fi

work=$(mktemp -d .cluster-ca.tmp.XXXXXX) || fail "The directory $dir is not writable"
log="$work/log"

# Shows the output of a failed command. The commands never print the password or the key.
fail_with_log() {
  cat "$log" >&2 || true
  fail "$1"
}

# the password is only passed in a file, never as an argument
head -c 16 /dev/urandom | od -An -v -tx1 | tr -d ' \r\n' > "$work/password"
[ "$(wc -c < "$work/password")" -eq 32 ] || fail "The password could not be generated"

"$keytool" -genkeypair -alias cluster-ca -keyalg RSA -keysize 3072 -sigalg SHA256withRSA \
  -validity "$days" -dname "$subject" -ext bc:c=ca:true,pathlen:0 -ext ku:c=keyCertSign,cRLSign \
  -keystore "$work/ca.p12" -storetype PKCS12 -storepass:file "$work/password" \
  > "$log" 2>&1 || fail_with_log "The CA certificate could not be created"

"$keytool" -exportcert -rfc -alias cluster-ca -file "$work/crt" \
  -keystore "$work/ca.p12" -storetype PKCS12 -storepass:file "$work/password" \
  > "$log" 2>&1 || fail_with_log "The CA certificate could not be exported"

"$java" "$bin/EncryptCaKey.java" "$work/ca.p12" "$work/password" cluster-ca "$work/key" \
  > "$log" 2>&1 || {
    # the exit code of EncryptCaKey.java for a subject without a CN
    [ $? -ne 10 ] || usage_error "$no_cn"
    fail_with_log "The CA key could not be encrypted"
  }

[ -s "$work/crt" ] && [ -s "$work/key" ] || fail "The CA could not be created"
chmod 644 "$work/crt"

# This fails if the file exists, so only one run can get past it, also without a lock. The
# certificate is written last: if it exists, the CA is complete.
if ! (set -o noclobber; : > cluster-ca.password) 2> /dev/null
then
  fail "Another run is creating the cluster CA in $dir, or the directory is not writable"
fi

claimed=true
mv -f "$work/password" cluster-ca.password
mv "$work/key" cluster-ca.key
mv "$work/crt" cluster-ca.crt
complete=true

echo "The cluster CA was created in $dir"
