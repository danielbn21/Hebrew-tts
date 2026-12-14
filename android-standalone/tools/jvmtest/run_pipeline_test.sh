#!/usr/bin/env bash
# Tests the chunk planner and the look-ahead pipeline (pure JVM, no Android needed).
# Includes a small simulation of Android's playback queue (it blocks audioAvailable() above 500 ms queued)
# comparing the old "synthesize on the playback thread" behaviour with the pipeline.
# Needs a Kotlin compiler (kotlinc) and a JDK on PATH. Takes about half a minute.
set -euo pipefail
cd "$(dirname "$0")"
SRC=../../app/src/main/java/com/example/hebrewttslocal
kotlinc $SRC/core/TextSegments.kt $SRC/tts/SpeechPipeline.kt PipelineTest.kt -include-runtime -d /tmp/pipeline-test.jar
java -jar /tmp/pipeline-test.jar
