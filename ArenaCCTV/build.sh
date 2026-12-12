#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "$0")"
build="$(pwd)/build"
sha=2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364
mkdir -p "$build/classes"

java_bin=""
if [[ -n "${JAVA_HOME:-}" ]]; then
    java_bin="$JAVA_HOME/bin/"
fi

download() {
    local url="$1"
    local destination="$2"
    if [[ ! -s "$destination" ]]; then
        curl --fail --silent --show-error --location --retry 2 "$url" -o "$destination.tmp"
        mv -- "$destination.tmp" "$destination"
    fi
}

download "https://fill-data.papermc.io/v1/objects/$sha/paper-26.3-273.jar" "$build/paper.jar"
printf '%s  %s\n' "$sha" "$build/paper.jar" | sha256sum --check
download https://repo.maven.apache.org/maven2/org/jetbrains/annotations/26.0.2/annotations-26.0.2.jar "$build/annotations.jar"
download https://repo.maven.apache.org/maven2/com/google/guava/guava/33.5.0-jre/guava-33.5.0-jre.jar "$build/guava.jar"
download https://repo.maven.apache.org/maven2/org/joml/joml/1.10.9/joml-1.10.9.jar "$build/joml.jar"

mojang_sha=d052f14d7a173734fba553711e5b570162e2f2a313267ee31a21b975a679be64
mkdir -p "$build/cache"
download "https://piston-data.mojang.com/v1/objects/33680f5f2ac32864d6d7cf5e56a705fdb3e05f4c/server.jar" "$build/cache/mojang_26.3.jar"
printf '%s  %s\n' "$mojang_sha" "$build/cache/mojang_26.3.jar" | sha256sum --check
"${java_bin}java" -Dpaperclip.patchonly=true -DbundlerRepoDir="$build" -jar "$build/paper.jar"
classpath="$(find "$build/libraries" -name '*.jar' -print | paste -sd:)"
classpath="$build/versions/26.3/paper-26.3.jar:$classpath"
"${java_bin}javac" --release 25 -encoding UTF-8 \
    -cp "$classpath:$build/annotations.jar:$build/guava.jar:$build/joml.jar" \
    -d "$build/classes" src/main/java/io/github/arenapvp/cctv/*.java
pack=ArenaCCTV-1.0.0-pack.zip
(
    cd resource-pack
    "${java_bin}jar" --create --no-manifest --date=2026-01-01T00:00:00Z --file "$build/$pack" pack.mcmeta assets
)
printf 'Manifest-Version: 1.0\npaperweight-mappings-namespace: mojang\n\n' > "$build/manifest.mf"
"${java_bin}jar" --create --manifest "$build/manifest.mf" --file "$build/ArenaCCTV-1.1.0.jar" \
    -C "$build/classes" . -C src/main/resources . -C "$build" "$pack"
printf '%s\n' "$build/ArenaCCTV-1.1.0.jar" "$build/$pack"
