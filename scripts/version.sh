#!/bin/bash
#
# Copyright (C) 2026  Henrique Almeida <me@h3nc4.com>
#
# This file is part of HyperGesture.
#
# This program is free software: you can redistribute it and/or modify
# it under the terms of the GNU General Public License as published by
# the Free Software Foundation, either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
# GNU General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with this program.  If not, see <https://www.gnu.org/licenses/>.

# Called by CI to update version numbers in various files based on the Git tag.
# Bash is deliberate: 10# below forces decimal, so a leading zero (1.09.0) is not read
# as octal the way POSIX sh/dash would read it. The validated X.Y.Z is stamped as
# written apart from that leading-zero stripping, so multi-digit components survive
# (1.0.10 and 1.10.0 are not mangled into 1.1.0 / 2.0.0 the way the old
# major*100+minor*10+patch encoding mangled them).
set -e

cd "$(dirname "$0")/../"

version="${1:-}"
version="${version#v}"
if [[ -z "${version}" ]]; then
  echo "usage: ${0} <version>" >&2
  exit 2
fi

case "${version}" in
  *.*.*) ;;
  *)
    echo "invalid version: ${version} (expected X.Y.Z)" >&2
    exit 2
    ;;
esac

major="${version%%.*}"
rest="${version#*.}"
minor="${rest%%.*}"
patch="${rest#*.}"

# Exactly three numeric components. A fourth dot hides in patch (1.2.3.4 -> patch=3.4)
# and fails here, as does any non-numeric or empty component; fail loudly instead of
# stamping the malformed value the way the old fall-through did.
for component in "${major}" "${minor}" "${patch}"; do
  case "${component}" in
    '' | *[!0-9]*)
      echo "invalid version: ${version} (expected three numeric components)" >&2
      exit 2
      ;;
    *) ;;
  esac
done

version="$((10#${major})).$((10#${minor})).$((10#${patch}))"

current_code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -n 1 || true)
case "${current_code}" in
  '' | *[!0-9]*)
    echo "could not read versionCode from app/build.gradle.kts" >&2
    exit 2
    ;;
  *) ;;
esac
new_code=$((10#${current_code} + 1))

sed -i "s/versionCode = .*/versionCode = ${new_code}/" app/build.gradle.kts
sed -i 's/versionName = ".*"/versionName = "'"${version}"'"/' app/build.gradle.kts
