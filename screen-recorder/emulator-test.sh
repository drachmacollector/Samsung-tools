#!/usr/bin/env bash
# Runs the recording tests on the connected emulator and shows the useful part of its log.
adb logcat -c
./gradlew connectedDebugAndroidTest
result=$?
adb logcat -d | grep -E "RESULT|AndroidRuntime|TestRunner|Recording|RecorderService|VideoEncoder|SoundRecorder|GlRenderer|MPEG4Writer|MediaProjection" | tail -150
exit $result
