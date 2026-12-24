#!/usr/bin/env bash
# Runs the recording tests on the connected emulator, then prints the useful part of its log.
# Pictures of the screens are printed as text lines that start with SHOT.
adb logcat -G 16M
adb logcat -c
./gradlew connectedDebugAndroidTest
result=$?
adb logcat -d > /tmp/log.txt
grep -E "RESULT|FATAL|TestRunner|[EW] (RecorderService|Recording|VideoEncoder|SoundRecorder|VideoSaver|EditorActivity) *:|Untrusted touch" /tmp/log.txt | grep -v SHOT | tail -300
grep -oE "SHOT *: .*" /tmp/log.txt
exit $result
