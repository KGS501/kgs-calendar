#!/usr/bin/env bash
# Puts the Android jars Robolectric needs into the local Maven repository, where it looks first.
# Robolectric fetches them itself, in one try from Maven Central, which often turns CI machines away
# (HTTP 429). The versions belong to the SDKs named in the tests' @Config; a missing one is still
# fetched by Robolectric.
set -euo pipefail
repository="$HOME/.m2/repository"
servers=(https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2)

# Version and SHA-512, as published on Maven Central.
jars=(
  "8.0.0_r4-robolectric-r1-i7 c55e2053f3ae35d617ce02b0ecd311c1f72fcd671eaff873fb203e106b2dc444b870677b71be546a062045fc0a473926bb1668bd43f9051176826aab3f732aab"
  "10-robolectric-5803371-i7 d8907eec0646ae1b71ec306cc61449c76c61a7a08eaca44eb4aa30937cfcf5dcaf7d0938cbea76b3bd85a83646b012ff499faa11cea45e32df7aff62e791951f"
  "11-robolectric-6757853-i7 686c3d5faf7772795fc28f356baf9a92dcd89dedc2f7a16720ce4eb8d7b5ee5932500c623c3028355cc13a14c855210bcba796180681a01b0a7f2a276eb5303d"
  "12-robolectric-7732740-i7 1fe2738ae44f06ec77ddfd61a04ab80d6d070a7692724d983855157065b13d31a2dc98363846d7f6178e287b0a445a71adf4f6661e8443b21b4682b433ca5399"
  "14-robolectric-10818077-i7 7cdc0b1306e7865f1acd25a363073149654caee5b8e278c5ae37ff4724185724eff39f0b0111800b521e640bb28698d9d2e655134a801569a0f07470e7b5f455"
)

matches() { echo "$2  $1" | sha512sum --check --status 2>/dev/null; }

for entry in "${jars[@]}"; do
  read -r version sum <<<"$entry"
  path="org/robolectric/android-all-instrumented/$version/android-all-instrumented-$version.jar"
  target="$repository/$path"
  if [[ -f "$target" ]] && matches "$target" "$sum"; then
    echo "$version is there"
    continue
  fi
  rm -f "$target"
  mkdir -p "$(dirname "$target")"
  # No --retry: after a 429 curl waits as long as the server asks, up to an hour, before the next one is tried.
  for server in "${servers[@]}" "${servers[@]}"; do
    if curl --fail --silent --show-error --location --max-time 300 \
      --output "$target.part" "$server/$path" && matches "$target.part" "$sum"; then
      mv "$target.part" "$target"
      echo "$version from $server"
      break
    fi
    rm -f "$target.part"
  done
  [[ -f "$target" ]] || { echo "Couldn't fetch $version" >&2; exit 1; }
done
