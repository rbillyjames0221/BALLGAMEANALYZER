#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/tests
if [[ -n "${ECJ_JAR:-}" ]]; then
 java -jar "$ECJ_JAR" -17 -d build/tests app/src/main/java/com/ballgame/analyzer/Motion.java app/src/main/java/com/ballgame/analyzer/AutoAnalyzer.java app/src/main/java/com/ballgame/analyzer/LiveTiming.java tests/MotionTest.java tests/AutoAnalyzerTest.java tests/LiveTimingTest.java
else
 javac -d build/tests app/src/main/java/com/ballgame/analyzer/Motion.java app/src/main/java/com/ballgame/analyzer/AutoAnalyzer.java app/src/main/java/com/ballgame/analyzer/LiveTiming.java tests/MotionTest.java tests/AutoAnalyzerTest.java tests/LiveTimingTest.java
fi
java -cp build/tests com.ballgame.analyzer.MotionTest

java -cp build/tests com.ballgame.analyzer.AutoAnalyzerTest

java -cp build/tests com.ballgame.analyzer.LiveTimingTest
