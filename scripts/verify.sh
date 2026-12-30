#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/tests
javac -encoding UTF-8 -d build/tests app/src/main/java/com/gl/installer/PackageSet.java tests/PackageSetTest.java
java -cp build/tests com.gl.installer.PackageSetTest
python3 - <<'PY2'
import xml.etree.ElementTree as ET
root=ET.parse('app/src/main/AndroidManifest.xml').getroot()
android='{http://schemas.android.com/apk/res/android}'
assert root.attrib['package']=='com.gl.installer'
acts=root.findall('.//activity')
assert len(acts)==1
filters=acts[0].findall('intent-filter')
actions={x.attrib.get(android+'name') for f in filters for x in f.findall('action')}
assert 'android.intent.action.VIEW' in actions
assert 'android.intent.action.INSTALL_PACKAGE' in actions
assert 'android.intent.action.MAIN' in actions
print('Manifest checks passed')
PY2
