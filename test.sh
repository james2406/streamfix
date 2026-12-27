#!/bin/bash
set -eu
cd "$(dirname "$0")"
source env.sh
mkdir -p out/tests
javac --release 11 -Xlint:all -d out/tests src/tv/streamfix/Transport.java tests/PacketTest.java
java -cp out/tests tv.streamfix.PacketTest
if [[ ! -f out/json.jar ]]; then
  curl -fsSL https://repo.maven.apache.org/maven2/org/json/json/20250517/json-20250517.jar -o out/json.jar
fi
echo "3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796  out/json.jar" | shasum -a 256 -c -
javac --release 11 -Xlint:all -cp out/json.jar:out/tests -d out/tests src/tv/streamfix/{Relay,Request,XtreamLogin}.java tests/LocalServer.java
python3 tests/http_test.py
