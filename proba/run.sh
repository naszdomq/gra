$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --list 2>/dev/null | grep -E "system-images;android-(3[5-9]|4|Can|Bak)" | awk -F'|' '{print $1,$2}' | sort -u
ls $ANDROID_HOME/platforms $ANDROID_HOME/build-tools
