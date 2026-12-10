#!/bin/sh
# Builds the LMS plugin zip and the repository file LMS reads it from, into dist/.
# Usage: lms-plugin/build.sh <base URL the zip is served from>
set -eu
cd "$(dirname "$0")"
base="${1:?base URL}"
version="$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' LyrAMP/install.xml)"
rm -rf dist && mkdir dist
# LMS wants install.xml at the top level of the zip. Fixed times keep the zip, and so its digest,
# the same for the same files.
(cd LyrAMP && find . -type f -exec touch -t 202001010000 {} + && zip -X -q -r ../dist/LyrAMP.zip .)
sha="$(sha1sum dist/LyrAMP.zip | cut -d' ' -f1)"
cat > dist/repo.xml <<XML
<?xml version="1.0"?>
<extensions>
  <details>
    <title lang="EN">LyrAMP</title>
  </details>
  <plugins>
    <plugin name="LyrAMP" version="$version" minTarget="8.0" maxTarget="*">
      <title lang="EN">LyrAMP helper</title>
      <desc lang="EN">Records the tracks the LyrAMP Android app played offline in LMS's play counts.</desc>
      <creator>LyrAMP</creator>
      <category>tools</category>
      <link>https://github.com/bakker/lyrion-android/tree/main/lms-plugin</link>
      <url>$base/LyrAMP.zip</url>
      <sha>$sha</sha>
    </plugin>
  </plugins>
</extensions>
XML
echo "LyrAMP $version: $sha"
