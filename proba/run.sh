#!/bin/bash
cd "$(dirname "$0")"
S=${ANDROID_HOME:-$ANDROID_SDK_ROOT}; J=$(ls $S/platforms/*/android.jar | tail -1); D=$(ls $S/build-tools/*/d8 | tail -1)
mkdir -p o; javac -source 11 -target 11 -cp $J -d o L.java 2>&1 | grep -v warning; $D --lib $J --output o/l.jar o/*.class
adb unroot; adb wait-for-device; adb push o/l.jar /data/local/tmp/l.jar
echo "== id"; adb shell 'id -u; getprop ro.build.type; getprop ro.debuggable'
echo "== limit bez portu"; adb shell 'CLASSPATH=/data/local/tmp/l.jar app_process / L' 2>&1
echo "== port na niby"; adb shell 'dumpsys usb add-port "matrix" dual --compliance-warnings 2>&1 | tail -3; dumpsys usb add-port matrix dual 2>&1 | tail -3; dumpsys usb connect-port matrix ufp sink device 2>&1 | tail -3'
adb shell "CLASSPATH=/data/local/tmp/l.jar app_process / L" 2>&1
echo "== usb"; adb shell 'dumpsys usb | grep -iE -A25 "port_manager|limit|power_transfer" | head -60'
echo "== logcat"; adb logcat -d | grep -iE 'limitpower|limit.?power|UsbPort' | tail -20
echo "== suspend"; adb shell "dumpsys usb reset"; adb shell 'cmd battery suspend_input' 2>&1 | head -4
echo "== shell perm"; adb shell 'dumpsys package com.android.shell | grep -E "MANAGE_USB|DEVICE_POWER"'
echo "== koniec"
