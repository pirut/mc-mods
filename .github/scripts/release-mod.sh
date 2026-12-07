#!/usr/bin/env bash
# Releases one mod: .github/scripts/release-mod.sh <folder in mods/>
#
# Makes the GitHub release <folder>-v<mod_version> with the mod's jars and the notes from its CHANGELOG.md, then
# uploads the jars to Modrinth (when the mod has a modrinth_project_id and the MODRINTH_TOKEN secret is set) and to
# CurseForge (when it has a curseforge_project_id and the CURSEFORGE_TOKEN secret is set).
# A version that is already on GitHub is not released again, but the store uploads still run: Modrinth skips a
# version it already has. CurseForge can't be asked that, so it only gets the files when the GitHub release was
# made in this run, or when CURSEFORGE_UPLOAD=1 (the "Upload to CurseForge too" box when run by hand).
# Expects the jars to be built already (./gradlew :<folder>:build).
#
# A mod's Minecraft 1.20.1 Forge build lives in a folder of its own (mods/chunks3-1.20.1 next to mods/chunks3) with
# the same mod id and store projects. Its jar is <mod_id>-forge-1.20.1-<version>.jar, its tag
# <folder>-v<version> (chunks3-1.20.1-v0.1.0-beta.9), and its store versions are kept apart from the main build's by
# the loader and game version: Modrinth version number <version>+forge-<mc>, CurseForge tags Forge + <mc>.
set -euo pipefail

mod=$1
dir="mods/$mod"
[ -f "$dir/gradle.properties" ] || { echo "::error::No mod at $dir"; exit 1; }

: "${RUNNER_TEMP:=/tmp}"

prop() { # key [file...]: the last value wins, like Gradle's mod-over-root order
  local key=$1; shift
  grep -h "^$key=" "$@" 2>/dev/null | tail -n1 | cut -d= -f2- | tr -d '\r' || true
}
id=$(prop mod_id "$dir/gradle.properties")
name=$(prop mod_name "$dir/gradle.properties")
version=$(prop mod_version "$dir/gradle.properties")
mc=$(prop minecraft_version gradle.properties "$dir/gradle.properties")
project=$(prop modrinth_project_id "$dir/gradle.properties")
cf_project=$(prop curseforge_project_id "$dir/gradle.properties")
required=$(prop modrinth_required "$dir/gradle.properties")
cf_required=$(prop curseforge_required "$dir/gradle.properties")
# Pirut Lib and Chunks3 are never nested in other mods' jars, so a mod that needs them (uses_pirut_lib=true,
# uses_chunks3=true) lists them as required dependencies on both stores, and launchers install them with it. Their
# store ids come from the library's own gradle.properties (modrinth_project_id, curseforge_slug). If a library isn't
# on CurseForge yet, the CurseForge upload fails instead of publishing a version that can't start; Modrinth is optional
# and is just skipped.
mr_missing=""
cf_missing=""
for lib in pirutlib chunks3; do
  flag=uses_$lib; [ "$lib" = pirutlib ] && flag=uses_pirut_lib
  [ "$mod" != "$lib" ] && [ "$(prop "$flag" "$dir/gradle.properties")" = true ] || continue
  lib_mr=$(prop modrinth_project_id "mods/$lib/gradle.properties")
  lib_cf=$(prop curseforge_slug "mods/$lib/gradle.properties")
  if [ -n "$lib_mr" ]; then required="${required:+$required,}$lib_mr"; else mr_missing="$mr_missing $lib"; fi
  if [ -n "$lib_cf" ]; then cf_required="${cf_required:+$cf_required,}$lib_cf"; else cf_missing="$cf_missing $lib"; fi
done
tag="$mod-v$version"
repo="${GITHUB_REPOSITORY:-pirut/mc-mods}"
release_url="https://github.com/$repo/releases/tag/$tag"

gh_status="Not run"
modrinth_status="Not run"
curseforge_status="Not run"

append_summary() {
  if [ -n "${RELEASE_SUMMARY_FILE:-}" ]; then
    printf '| `%s` (%s) | `%s` | %s | %s | %s |\n' \
      "$mod" "${name:-$mod}" "$version" "$gh_status" "$modrinth_status" "$curseforge_status" \
      >> "$RELEASE_SUMMARY_FILE"
  fi
}

fresh=1
if gh release view "$tag" >/dev/null 2>&1; then
  echo "$tag is already on GitHub; checking the stores."
  fresh=0
fi

# This version's section of the mod's CHANGELOG.md
awk -v v="$version" '$0 == "## " v {on=1; next} /^## / {on=0} on' "$dir/CHANGELOG.md" > "$RUNNER_TEMP/notes-$mod.md"
if [ ! -s "$RUNNER_TEMP/notes-$mod.md" ]; then
  echo "::error::$dir/CHANGELOG.md has no '## $version' section"
  gh_status="Failed (missing CHANGELOG section)"
  append_summary
  exit 1
fi

dist="$RUNNER_TEMP/dist-$mod"
rm -rf "$dist" && mkdir -p "$dist"
jars=()
for loader in neoforge fabric forge; do
  jar="$dir/$loader/build/libs/$id-$loader-$mc-$version.jar"
  if [ -f "$jar" ]; then cp "$jar" "$dist/" && jars+=("$loader"); fi
done
if [ ${#jars[@]} -eq 0 ]; then
  echo "::error::No jars for $mod $version; build it first"
  gh_status="Failed (no jars built)"
  append_summary
  exit 1
fi
if [ "$mod" = cc-agent ]; then
  [ "${#jars[@]}" -eq 2 ] || { echo "::error::Both CC: Agent loaders are required"; exit 1; }
  python3 .github/scripts/check-store-archive.py "$dist"/*.jar
fi
( cd "$dist" && sha256sum *.jar > SHA256SUMS.txt )

notes="$RUNNER_TEMP/release-notes-$mod.md"
{
  cat "$RUNNER_TEMP/notes-$mod.md"
  echo
  echo "For Minecraft $mc: $(for l in "${jars[@]}"; do printf '`%s` ' "$id-$l-$mc-$version.jar"; done)"
  echo
  echo '```'; cat "$dist/SHA256SUMS.txt"; echo '```'
} > "$notes"

# The main build's release is titled "<name> <version>"; a Forge 1.20.1 build of the same version says so, so the two
# releases can be told apart on GitHub.
title="$name $version"
[ "${jars[*]}" = forge ] && title="$name $version for Forge $mc"

if [ "$fresh" = 1 ]; then
  pre=()
  case "$version" in *-alpha*|*-beta*|*-rc*) pre=(--prerelease) ;; esac
  target="${RELEASE_TARGET:-$(git rev-parse HEAD)}"
  if gh release create "$tag" "$dist"/* --title "$title" --notes-file "$notes" \
    --target "$target" --latest=false "${pre[@]}"; then
    echo "Released $tag"
    gh_status="[\`$tag\`]($release_url) (created)"
  else
    echo "::error::Failed to create GitHub release $tag"
    gh_status="Failed"
    append_summary
    exit 1
  fi
else
  gh_status="[\`$tag\`]($release_url) (existing)"
fi

changelog=$(cat "$RUNNER_TEMP/notes-$mod.md")
case "$version" in *-beta*) type=beta ;; *-alpha*) type=alpha ;; *) type=release ;; esac
agent="${GITHUB_REPOSITORY:-pirut/mc-mods} release workflow"
failed=0

modrinth() {
if [ -z "$project" ]; then
  echo "$mod has no modrinth_project_id: not on Modrinth."
  modrinth_status="Not configured"
  return 0
fi
if [ -z "${MODRINTH_TOKEN:-}" ]; then
  echo "::notice::No MODRINTH_TOKEN secret, so $tag was not uploaded to Modrinth."
  modrinth_status="Skipped (no token)"
  return 0
fi
if [ -n "$mr_missing" ]; then
  # Modrinth is optional: skip it (never fail the release) when a library the mod needs isn't there.
  echo "::notice::$mod needs$mr_missing, which isn't on Modrinth, so $tag was not uploaded to Modrinth."
  modrinth_status="Skipped (dependency not on Modrinth:$mr_missing)"
  return 0
fi
api=https://api.modrinth.com/v2
# modrinth_required: comma-separated Modrinth project ids the mod needs on every loader.
deps_common=$(jq -nc --arg r "$required" '$r | split(",") | map(gsub("^\\s+|\\s+$"; "") | select(length > 0)) | unique | map({project_id: ., dependency_type: "required"})')
local mr_uploaded=0 mr_skipped=0

upload() { # version-number title jar-file loaders-json dependencies-json
  status=$(curl -sS -o /dev/null -w '%{http_code}' -A "$agent" -H "Authorization: $MODRINTH_TOKEN" \
    "$api/project/$project/version/$1")
  if [ "$status" = 200 ]; then
    echo "$1 is already on Modrinth; nothing to upload."
    mr_skipped=$((mr_skipped + 1))
    return 0
  fi
  jq -n --arg project "$project" --arg name "$2" --arg number "$1" --arg changelog "$changelog" \
    --arg type "$type" --arg mc "$mc" --argjson loaders "$4" --argjson deps "$5" \
    '{project_id: $project, name: $name, version_number: $number, changelog: $changelog,
      version_type: $type, loaders: $loaders, game_versions: [$mc], dependencies: $deps,
      featured: false, status: "listed", file_parts: ["jar"], primary_file: "jar"}' > "$RUNNER_TEMP/modrinth.json"
  curl -sS --fail-with-body -A "$agent" -H "Authorization: $MODRINTH_TOKEN" \
    -F "data=<$RUNNER_TEMP/modrinth.json;type=application/json" \
    -F "jar=@$dist/$3;type=application/java-archive" \
    "$api/version" > "$RUNNER_TEMP/modrinth-response.json" \
    || { cat "$RUNNER_TEMP/modrinth-response.json"; echo; echo "::error::Modrinth upload of $1 failed."; modrinth_status="Failed"; return 1; }
  echo "Uploaded $1 to Modrinth (version id $(jq -r .id "$RUNNER_TEMP/modrinth-response.json"))"
  mr_uploaded=$((mr_uploaded + 1))
}

for loader in "${jars[@]}"; do
  jar="$id-$loader-$mc-$version.jar"
  if [ "$loader" = neoforge ]; then
    upload "$version" "$name $version" "$jar" '["neoforge"]' "$deps_common" || return 1
  elif [ "$loader" = forge ]; then
    # The same Modrinth project as the main build, so the version number carries the loader and game version.
    upload "$version+forge-$mc" "$name $version for Forge $mc" "$jar" '["forge"]' "$deps_common" || return 1
  else
    # Fabric API's Modrinth project id is P7dR8mSH.
    deps=$(jq -c '. + [{project_id: "P7dR8mSH", dependency_type: "required"}]' <<<"$deps_common")
    upload "$version+fabric" "$name $version for Fabric" "$jar" '["fabric", "quilt"]' "$deps" || return 1
  fi
done

if [ "$mr_uploaded" -gt 0 ]; then
  modrinth_status="[Uploaded](https://modrinth.com/project/$project)"
else
  modrinth_status="[Already published](https://modrinth.com/project/$project)"
fi
}

curseforge() {
if [ -z "$cf_project" ]; then
  echo "$mod has no curseforge_project_id: not on CurseForge."
  curseforge_status="Not configured"
  return 0
fi
if [ "$fresh" != 1 ] && [ "${CURSEFORGE_UPLOAD:-}" != 1 ]; then
  echo "$tag was released before, so it is not uploaded to CurseForge again (tick 'Upload to CurseForge too' to force it)."
  curseforge_status="Skipped (already released)"
  return 0
fi
if [ -z "${CURSEFORGE_TOKEN:-}" ]; then
  echo "::notice::No CURSEFORGE_TOKEN secret, so $tag was not uploaded to CurseForge."
  curseforge_status="Skipped (no token)"
  return 0
fi
if [ -n "$cf_missing" ]; then
  echo "::error::$mod needs$cf_missing, which has no curseforge_slug yet, so $tag was not uploaded to CurseForge (it would install without its dependency)."
  curseforge_status="Failed (dependency not on CurseForge:$cf_missing)"
  return 1
fi
local cf=https://minecraft.curseforge.com/api
get() { curl -sS --fail-with-body -A "$agent" -H "X-Api-Token: $CURSEFORGE_TOKEN" "$cf/$1"; }
get game/version-types > "$RUNNER_TEMP/cf-types.json" || { cat "$RUNNER_TEMP/cf-types.json"; echo "::error::CurseForge refused the token."; curseforge_status="Failed (auth)"; return 1; }
get game/versions > "$RUNNER_TEMP/cf-versions.json" || { cat "$RUNNER_TEMP/cf-versions.json"; echo "::error::Could not read CurseForge game versions."; curseforge_status="Failed (metadata)"; return 1; }
id_of() { # name type-slug-pattern: CurseForge's id for a game version, loader, Java or side tag
  jq -r --arg n "$1" --arg t "$2" --slurpfile types "$RUNNER_TEMP/cf-types.json" \
    '($types[0] | map(select(.slug | test($t))) | map(.id)) as $ids
     | map(select(.name == $n and ((.gameVersionTypeID as $g | $ids | index($g)) != null))) | .[0].id // empty' \
    "$RUNNER_TEMP/cf-versions.json"
}
local mcv neo fab forge quilt extras java l
mcv=$(id_of "$mc" "^minecraft-") ; neo=$(id_of NeoForge '^modloader$'); fab=$(id_of Fabric '^modloader$')
forge=$(id_of Forge '^modloader$'); quilt=$(id_of Quilt '^modloader$')
[ -n "$mcv" ] || { echo "::error::CurseForge has no Minecraft $mc tag."; curseforge_status="Failed (tags)"; return 1; }
for l in "${jars[@]}"; do
  case "$l" in neoforge) [ -n "$neo" ] ;; fabric) [ -n "$fab" ] ;; forge) [ -n "$forge" ] ;; esac \
    || { echo "::error::CurseForge has no $l loader tag."; curseforge_status="Failed (tags)"; return 1; }
done
# Minecraft before 1.20.5 runs on Java 17, later versions on Java 21.
case "$mc" in 1.20|1.20.[0-4]|1.1[0-9]|1.1[0-9].*) java=17 ;; *) java=21 ;; esac
# Java and side tags only help players filter; left off if CurseForge renames them.
extras=$(for t in "Java $java:^java$" "Client:^environment$" "Server:^environment$"; do id_of "${t%%:*}" "${t#*:}"; done | jq -sc '.')
# curseforge_required: comma-separated CurseForge project slugs the mod needs on every loader.
cf_deps_common=$(jq -nc --arg r "$cf_required" '$r | split(",") | map(gsub("^\\s+|\\s+$"; "") | select(length > 0)) | unique | map({slug: ., type: "requiredDependency"})')
cf_upload() { # display-name jar game-version-ids-json relations-json
  jq -n --arg name "$1" --arg changelog "$changelog" --arg type "$type" \
    --argjson versions "$3" --argjson extras "$extras" --argjson relations "$4" \
    '{displayName: $name, changelog: $changelog, changelogType: "markdown", releaseType: $type,
      gameVersions: ($versions + $extras)}
      + (if ($relations | length) > 0 then {relations: {projects: $relations}} else {} end)' > "$RUNNER_TEMP/curseforge.json"
  if [ "${CURSEFORGE_DRY_RUN:-}" = 1 ]; then
    echo "Dry run, not uploaded: $2 with $(jq -c 'del(.changelog)' "$RUNNER_TEMP/curseforge.json")"; return 0
  fi
  curl -sS --fail-with-body -A "$agent" -H "X-Api-Token: $CURSEFORGE_TOKEN" \
    -F "metadata=<$RUNNER_TEMP/curseforge.json;type=application/json" \
    -F "file=@$dist/$2;type=application/java-archive" \
    "$cf/projects/$cf_project/upload-file" > "$RUNNER_TEMP/curseforge-response.json" \
    || { cat "$RUNNER_TEMP/curseforge-response.json"; echo; echo "::error::CurseForge upload of $2 failed."; curseforge_status="Failed"; return 1; }
  echo "Uploaded $2 to CurseForge as file $(jq -r .id "$RUNNER_TEMP/curseforge-response.json"); it goes live after CurseForge's review."
}
for loader in "${jars[@]}"; do
  jar="$id-$loader-$mc-$version.jar"
  if [ "$loader" = neoforge ]; then
    cf_upload "$name $version (NeoForge)" "$jar" "[$mcv, $neo]" "$cf_deps_common" || return 1
  elif [ "$loader" = forge ]; then
    cf_upload "$name $version (Forge $mc)" "$jar" "[$mcv, $forge]" "$cf_deps_common" || return 1
  else
    cf_upload "$name $version (Fabric)" "$jar" "$(jq -nc --argjson q "${quilt:-null}" "[$mcv, $fab, \$q] | map(select(. != null))")" \
      "$(jq -c '. + [{slug: "fabric-api", type: "requiredDependency"}]' <<<"$cf_deps_common")" || return 1
  fi
done

if [ "${CURSEFORGE_DRY_RUN:-}" = 1 ]; then
  curseforge_status="Dry run"
else
  curseforge_status="Uploaded (in review)"
fi
}

modrinth || failed=1
curseforge || failed=1
append_summary
exit $failed
