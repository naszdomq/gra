adb wait-for-device; adb install -r hog/build/outputs/apk/debug/hog-debug.apk; adb push proba/dev.sh /data/local/tmp/ ; timeout 720 adb shell sh /data/local/tmp/dev.sh
