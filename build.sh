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

unzip -oq "$build/paper.jar" 'META-INF/libraries/*.jar' -d "$build"
classpath="$(find "$build/META-INF/libraries" -name '*.jar' -print | paste -sd:)"
"${java_bin}javac" --release 25 -encoding UTF-8 \
    -cp "$classpath:$build/annotations.jar:$build/guava.jar:$build/joml.jar" \
    -d "$build/classes" src/main/java/io/github/arenapvp/boatgp/*.java
pack=BoatGP-1.2.0-resource-pack.zip
(
    cd resource-pack
    "${java_bin}jar" --create --no-manifest --date=2026-01-01T00:00:00Z --file "$build/$pack" pack.mcmeta assets
)
"${java_bin}jar" --create --file "$build/BoatGP-1.2.0.jar" \
    -C "$build/classes" . -C src/main/resources . -C "$build" "$pack"
printf '%s\n' "$build/BoatGP-1.2.0.jar" "$build/$pack"
