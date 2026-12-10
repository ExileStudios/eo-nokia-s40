#!/bin/sh
# Build build/eo-nokia-s40.jar and .jad: javac against the CLDC 1.1 / MIDP 2.0 API (Java 1.3 class files), then
# ProGuard shrinks the classes and preverifies them for CLDC.
#
#   JAVA8_HOME=/path/to/jdk8 MIDP_API=/path/to/api-jars PROGUARD=/path/to/proguard.jar sh tools/build.sh
#
# MIDP_API holds cldcapi11-2.0.4.jar and midpapi20-2.0.4.jar (MicroEmulator's API stubs, Maven Central).
# EO_SERVER, EO_ACCOUNT and EO_PASSWORD go into the JAD and the manifest (the online mode's server and login).
set -e
cd "$(dirname "$0")/.."
: "${JAVA8_HOME:?set JAVA8_HOME to a JDK 8 (javac 8 still writes Java 1.3 class files)}"
: "${MIDP_API:?set MIDP_API to the folder with cldcapi11-2.0.4.jar and midpapi20-2.0.4.jar}"
: "${PROGUARD:?set PROGUARD to proguard.jar}"
EO_SERVER="${EO_SERVER:-socket://127.0.0.1:47331}"
EO_ACCOUNT="${EO_ACCOUNT:-pocket}"
EO_PASSWORD="${EO_PASSWORD:-pocket40}"
win() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else echo "$1"; fi; }
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=';' ;; *) SEP=':' ;; esac
export MSYS2_ARG_CONV_EXCL="*"  # Git Bash: pass class paths to java unchanged
API="$(win "$MIDP_API/cldcapi11-2.0.4.jar")$SEP$(win "$MIDP_API/midpapi20-2.0.4.jar")"
NAME=eo-nokia-s40
VERSION=0.1.0

rm -rf build/classes build/stage
mkdir -p build/classes build/stage
"$JAVA8_HOME/bin/javac" -nowarn -Xlint:-options -source 1.3 -target 1.3 -bootclasspath "$API" \
  -d build/classes src/eo/*.java
test -f build/classes/eo/Main.class

manifest() {
  echo "MIDlet-1: EO S40, , eo.Main"
  echo "MIDlet-Name: EO S40"
  echo "MIDlet-Vendor: exilestudios"
  echo "MIDlet-Version: $VERSION"
  [ -n "$1" ] && echo "MIDlet-Jar-URL: $NAME.jar" && echo "MIDlet-Jar-Size: $1"
  echo "MicroEdition-Configuration: CLDC-1.1"
  echo "MicroEdition-Profile: MIDP-2.0"
  echo "MIDlet-Permissions-Opt: javax.microedition.io.Connector.socket"
  echo "EO-Server: $EO_SERVER"
  echo "EO-Account: $EO_ACCOUNT"
  echo "EO-Password: $EO_PASSWORD"
}
{ echo "Manifest-Version: 1.0"; manifest; } >build/MANIFEST.MF
cp -r build/classes/eo build/stage/
cp res/*.png res/*.bin build/stage/
"$JAVA8_HOME/bin/jar" cfm build/unshrunk.jar build/MANIFEST.MF -C build/stage .

"$JAVA8_HOME/bin/java" -jar "$(win "$PROGUARD")" @tools/proguard.pro \
  -injars build/unshrunk.jar -outjars "build/$NAME.jar" -libraryjars "$API" >build/proguard.log 2>&1 \
  || { cat build/proguard.log; exit 1; }
SIZE=$(wc -c <"build/$NAME.jar" | tr -d ' ')
manifest "$SIZE" >"build/$NAME.jad"
rm -rf build/unshrunk.jar build/stage
echo "build/$NAME.jar: $SIZE bytes"
