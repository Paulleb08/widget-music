set -x
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb install -r fakemusic/build/outputs/apk/debug/fakemusic-debug.apk
adb shell appops set --uid local.musicwidget MANAGE_EXTERNAL_STORAGE allow
adb shell 'wm size 1080x2400; wm density 420'; sleep 8
for w in default 1080x2400 2160x2400 3000x2000 1440x3200; do
  [ $w = default ] || adb shell am start-foreground-service -n com.apple.android.music/local.fakemusic.FakeMusic --es wallpaper $w
  sleep 6; adb shell input keyevent HOME; sleep 6
  adb exec-out screencap -p > probe-$w-screen.png
  adb logcat -c
  adb shell am instrument -w -e class local.musicwidget.WallpaperProbe local.musicwidget.test/android.test.InstrumentationTestRunner
  echo "PROBE $w: $(adb logcat -d -s PROBE:I | grep drawable)"
  adb pull /sdcard/Android/data/local.musicwidget/files/wall.png probe-$w-wall.png
  adb shell dumpsys window windows | grep -i -A45 'ImageWallpaper' | grep -i -E 'frame|scale|offset|mWallpaper|Requested' | head -12
done
