#!/bin/sh
# Run the JAR in FreeJ2ME, headless, with a key script. Writes OUT.rgb (raw RGB24 frames), OUT.keys (keys held per
# frame) and the script's screenshots in SHOTS/. OUT "-" records no frames (the second phone).
#
#   FREEJ2ME_CLASSES=/path/to/freej2me/classes sh tools/capture.sh SCRIPT OUT [SHOTS] [SIZE] [--prop K=V ...]
#
# FREEJ2ME_CLASSES: FreeJ2ME (github.com/hex007/freej2me) compiled to a class folder or a jar. emu/ (the harness
# and the socket:// Connector) is compiled against it here and put in front of it on the class path.
# JAVA_HOME (optional): the Java that runs the emulator (8 or later).
set -e
cd "$(dirname "$0")/.."
: "${FREEJ2ME_CLASSES:?set FREEJ2ME_CLASSES to FreeJ2ME's compiled classes}"
SCRIPT=$1
OUT=$2
SHOTS=${3:-work/shots}
SIZE=${4:-240x320}
shift 2; [ $# -gt 0 ] && shift; [ $# -gt 0 ] && shift
win() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else echo "$1"; fi; }
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=';' ;; *) SEP=':' ;; esac
export MSYS2_ARG_CONV_EXCL="*"  # Git Bash: pass class paths to java unchanged
JAVA=java; JAVAC=javac
[ -n "$JAVA_HOME" ] && JAVA="$JAVA_HOME/bin/java" && JAVAC="$JAVA_HOME/bin/javac"
FJ="$(win "$FREEJ2ME_CLASSES")"
mkdir -p work/emu "$SHOTS"
if [ ! -f work/emu/Harness.class ] || [ -n "$(find emu -newer work/emu/Harness.class -name '*.java')" ]; then
  "$JAVAC" -nowarn -encoding UTF-8 -cp "$FJ" -d work/emu emu/Harness.java emu/javax/microedition/io/Connector.java
fi
if [ "$OUT" = "-" ]; then FRAMES=""; else FRAMES="--out $OUT.rgb --keys $OUT.keys"; fi
exec "$JAVA" -Djava.awt.headless=true -Xmx256m -cp "work/emu$SEP$FJ" Harness --jar build/eo-nokia-s40.jar \
  --size "$SIZE" --script "$SCRIPT" $FRAMES --shots "$SHOTS" "$@"
