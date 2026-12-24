"""CI, on the emulator: the widget on the real Home Screen, with a player. First argument: gestures or looks."""
import io, re, subprocess, sys, time
from PIL import Image

PART = sys.argv[1]
APK = "app/build/outputs/apk/debug/app-debug.apk"

def adb(*a, binary=False):
    out = subprocess.run(["adb", *a], capture_output=True).stdout
    return out if binary else out.decode(errors="replace")

def sh(cmd): return adb("shell", cmd)

FAKE = "am start-foreground-service -n com.apple.android.music/local.fakemusic.FakeMusic"
def music(do): sh(f"{FAKE} --es do {do}"); time.sleep(.5)

def screen(): return Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")

shots = 0
def shot(name):
    global shots
    shots += 1
    im = screen(); im.save(f"e2e-{shots:02d}-{name}.png")
    return im

def fail(msg):
    shot("FAIL")
    print("SCREEN:", xml[:200], *re.findall(r"<node [^>]*>", xml), sep="\nNODE ")
    print("CRASHES:", sh("logcat -d -b crash")[-5000:])
    print("LOG:", sh("logcat -d | grep -i -E 'musicwidget|fakemusic' | grep -v -E 'InfoDumper|CoreBack|AppsFilter|AppWidgetService|WindowManager|ImeTracker|ActivityThread' | tail -80"))
    print("APP:", sh("logcat -d -s MusicWidget AndroidRuntime | tail -60"), sh("dumpsys activity processes local.musicwidget | grep -i -E 'proc|froz|adj' | head -30"))
    print("THREADS:", sh("su 0 debuggerd -b $(pidof local.musicwidget)")[:9000])
    print("SERVICE:", sh("dumpsys accessibility | grep -A3 -i -E 'bound services|enabled services|crashed'")[:1500], sh("dumpsys window windows | grep -i musicwidget")[:800])
    print("PLAYER:", player(), "PAD:", pad())
    sys.exit("FAIL: " + msg)

xml = ""  # what find saw last
def find(pattern):
    """Bounds of the first node on screen whose XML matches. Paused meanwhile: Android waits for a still screen, and the
    equalizer never is. Android also stops our gestures during this: see pad()."""
    global xml
    was = player()[0] in PLAYING
    if was: music("pause"); time.sleep(1)
    xml = sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml 2>&1; cat /sdcard/u.xml")
    if was: music("play")
    if "t responding" in xml:  # the emulator's launcher, busy at first
        x, y = middle([int(n) for n in re.search(r'text="Wait"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]', xml).groups()])
        sh(f"input tap {x} {y}"); return
    for node in re.findall(r"<node [^>]*>", xml):
        if re.search(pattern, node):
            return [int(n) for n in re.findall(r"\d+", re.search(r'bounds="([^"]*)"', node)[1])]

def wait(what, check, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        r = check()
        if r: return r
        time.sleep(0.3)
    fail(what)

def middle(b): return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
def tap(b): x, y = middle(b); sh(f"input tap {x} {y}")
def id(name): return rf'resource-id="local.musicwidget:id/{name}"'

def player():
    s = sh("dumpsys media_session")
    s = s[s.find("com.apple.android.music"):]
    state = re.search(r"state=PlaybackState \{state=(\w+)\(?(\d*)", s)
    title = re.search(r"description=(Track \d)", s)
    return (state and (state[2] or state[1])), (title and title[1])
PLAYING, PAUSED = ("3", "PLAYING"), ("2", "PAUSED")
def playing(): return player()[0] in PLAYING
def paused(): return player()[0] in PAUSED

def pad():
    """Where the app feels the finger, when it does."""
    s = sh("dumpsys window windows"); at = s.find("MusicWidgetPad}:")
    f = at >= 0 and re.search(r"[ \[]frame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", s[at:])
    return f and [int(n) for n in f.groups()]

RED, BLUE, GREEN = (229, 57, 53), (30, 136, 229), (67, 160, 71)
def near(p, color): return all(abs(x - y) < 16 for x, y in zip(p, color))
def at(im, x, y): return im.getpixel((int(card[0] + x * (card[2] - card[0])), int(card[1] + y * (card[3] - card[1]))))
def shows(color): return near(at(screen(), .1, .5), color)

card = None  # the widget's place
page = 0     # of the Home Screen, where the widget is
def home_widget(where=pad, seconds=6):
    """Goes to the widget."""
    global card, page
    sh("input keyevent HOME"); time.sleep(1.5); sh("input keyevent HOME"); time.sleep(1)  # the second goes to the first page
    w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
    for page in range(3):
        end = time.time() + seconds
        while time.time() < end:
            card = where()
            if card: return card
            time.sleep(.3)
        sh(f"input swipe {int(w * .85)} {int(h * .7)} {int(w * .1)} {int(h * .7)} 200"); time.sleep(1)

def swipe(dx, dy=0, ms=200):
    """Across this share of the widget."""
    x, y = middle(card); w = card[2] - card[0]
    sh(f"input swipe {int(x - dx * w / 2)} {int(y - dy * w / 2)} {int(x + dx * w / 2)} {int(y + dy * w / 2)} {ms}")

def track(n, what):
    """The player gets to track n, and stays there."""
    wait(f"{what}: not on track {n}", lambda: player()[1] == f"Track {n}", 8)
    time.sleep(1.5)
    if player()[1] != f"Track {n}": fail(f"{what}: went on to {player()[1]} by itself")
    if pad() != card: fail(f"{what}: the Home Screen moved, {pad()} instead of {card}")

def skip(dx, n, what, ms=200):
    wait(what + ": no pad", lambda: pad() == card); swipe(dx, 0, ms); track(n, what)

# As on a phone with the published version: its widget on the Home Screen, then this version over it.
sh("logcat -G 16M; wm size 1080x2400; wm density 420; settings put global hide_error_dialogs 1; settings put global animator_duration_scale 1; settings put secure long_press_timeout 400"); time.sleep(5)
sh(FAKE); time.sleep(2)
music("pause")
print(adb("install", "-r", "old.apk"), sh("dumpsys package local.musicwidget | grep versionCode"))
def app():
    """The app on screen, and its add button. Again if needed: the emulator is busy at first."""
    sh("cmd notification allow_listener local.musicwidget/local.musicwidget.MediaListener; am start -W -n local.musicwidget/.SettingsActivity"); time.sleep(2)
    return find('text="Ajouter')
def offer():
    button = app()
    if button: tap(button); time.sleep(3); return find(r'(?i)text="Add (to home screen|automatically|widget)?"|text="Add"')
tap(wait("the launcher did not offer to add the widget", offer, 120)); time.sleep(3)
wait("the old widget is not on the Home Screen", lambda: home_widget(lambda: find(id("card")), 1), 40); shot("old-version")
print(adb("install", "-r", APK), sh("dumpsys package local.musicwidget | grep versionCode")); time.sleep(4)
wait("updated: widget lost", lambda: home_widget(lambda: find(id("card")), 1), 40)
wait("updated: wrong cover", lambda: shows(RED)); shot("updated-paused")
print("UPDATED OVER THE OLD VERSION")

# Without the gestures' permission.
tap(card); wait("without gestures, a tap did not play", playing, 8); time.sleep(2); shot("playing")
dots = [[at(im, .077 + .036 * i, .914 - .036 * k)[1] for i in range(4) for k in range(1, 4)] for im in (screen() for _ in range(8))]
between = sum(110 < g < 215 for d in dots for g in d); changes = sum(a != b for a, b in zip(dots, dots[1:]))
print(f"EQUALIZER: {changes} changes in 8 pictures, {between} dots half lit")
if changes < 5 or between < 4: fail(f"the equalizer is not smooth: {dots}")
def dance(): a, b, c = (screen().crop((card[0], card[1] + (card[3] - card[1]) * 3 // 4, card[0] + (card[2] - card[0]) // 4, card[3])).tobytes() for _ in range(3)); return a != b or b != c
for i in range(5):
    tap(card); wait("without gestures, a tap did not pause", paused, 8); wait(f"{i}: paused, the widget does not follow", lambda: not dance(), 8)
    if i < 4: tap(card); wait("without gestures, a tap did not play", playing, 8); wait(f"{i}: playing, the widget does not follow", dance, 8)
print("TAP WORKS WITHOUT GESTURES")

sh("am start -W -n local.musicwidget/.SettingsActivity"); time.sleep(2); shot("app-steps")
if not find(id("gestures")): fail("the app does not offer the gestures")
sh("settings put secure enabled_accessibility_services local.musicwidget/local.musicwidget.Touch; settings put secure accessibility_enabled 1"); sh("input keyevent HOME"); time.sleep(2)
sh("am start -W -n local.musicwidget/.SettingsActivity"); time.sleep(2)
if find(id("gestures")): fail("gestures given, still asked")
real = card; wait("no pad on the Home Screen", home_widget, 40)
print("PAD:", card, "WIDGET:", real)
if max(abs(a - b) for a, b in zip(card, real)) > 2: fail("the pad is not over the widget")
music("play")

def gestures():
    global card
    tap(card); wait("a tap did not pause", paused, 8); tap(card); wait("a tap did not play", playing, 8)
    x, y = middle(card); w = card[2] - card[0]
    sh(f"input swipe {x} {y} {x + 5} {y + 3} 90"); wait("a tap that trembles did not pause", paused, 8); tap(card); wait("no play", playing, 8)
    # The next card comes at once: neither the empty plate nor the gray note while the player is still silent.
    sh(f"{FAKE} --ei slow 3"); wait("no pad", lambda: pad() == card); swipe(-.7); seen = [screen() for _ in range(6)]
    looks = [at(im, .5, .8) for im in seen]; print("AFTER A SWIPE:", looks)
    for i, im in enumerate(seen): im.crop(card).save(f"e2e-swipe-{i}.png")
    if sum(min(p) > 225 for p in looks) > 1: fail("an empty plate after a swipe")
    if any(max(p) < 75 and max(p) - min(p) < 12 for p in looks): fail("a gray note after a swipe")
    if not any(near(p, RED) for p in looks[1:]): fail("the next card did not wait for its cover")
    track(2, "left"); sh(f"{FAKE} --ei slow 1"); wait("the new cover does not show", lambda: shows(BLUE)); shot("blue")
    skip(.7, 1, "right"); wait("the old cover does not show", lambda: shows(RED))
    swipe(-.15, 0, 400); track(1, "a small move")

    # The cover follows the finger.
    sh("settings put secure long_press_timeout 5000"); time.sleep(1)
    for name, dx, dy in (("next", -.5, 0), ("previous", .5, 0), ("up", 0, -.5)):
        sh("; ".join(f"input motionevent {a} {int(x + dx * w * s)} {int(y + dy * w * s)}" for a, s in (("DOWN", 0), ("MOVE", .3), ("MOVE", .7), ("MOVE", 1))))
        im = shot("finger-" + name)
        stays, uncovered = (.02 if dx < 0 else .98, .3), (.98 if dx < 0 else .02, .3)
        if dx and not near(at(im, *stays), RED): fail(name + ": the cover is not under the finger")
        if near(at(im, *uncovered) if dx else at(im, .7, .95), RED): fail(name + ": the cover did not move")
        sh("; ".join(f"input motionevent {a} {int(x + dx * w * s)} {int(y + dy * w * s)}" for a, s in (("MOVE", .5), ("MOVE", 0), ("UP", 0)))); time.sleep(1)
        track(1, name + " and back"); wait("did not come back", lambda: shows(RED))
    sh("settings put secure long_press_timeout 400"); time.sleep(1)
    print("FOLLOWS THE FINGER")

    slow = []
    for ms in (400, 250, 150, 80):
        done = 0
        for _ in range(8):
            before = player()[1]; swipe(-.7, 0, ms); time.sleep(1.2); done += player()[1] != before
        print(f"SWIPES {ms} ms: {done} of 8")
        if done < 8: slow.append(f"{done} of 8 swipes of {ms} ms")
    before = int(player()[1][-1]); swipe(-.7, 0, 100); swipe(-.7, 0, 100); track((before + 1) % 3 + 1, "two swipes in a row")
    while player()[1] != "Track 1": swipe(-.7); time.sleep(1.5)
    if not playing(): fail("a swipe also paused")

    # Nothing's second page.
    wait("no pad", lambda: pad() == card); swipe(0, -.7); time.sleep(2); im = shot("info")
    if not near(at(im, .2, .4), RED) or near(at(im, .6, .4), RED): fail("no second page")
    def bar():
        im = screen(); return sum(sum(at(im, i / 200, .8865)) < 250 for i in range(20, 178)) / 158
    a = bar(); time.sleep(12); z = bar(); print(f"PROGRESS: {a:.2f} then {z:.2f}")
    if not .3 < a < z - .05: fail("the progress bar does not follow the track")
    skip(-.7, 2, "second page, left"); shot("info-blue")
    swipe(0, .7); time.sleep(2); wait("the cover did not come back", lambda: shows(BLUE))
    skip(.7, 1, "back"); track(1, "back")

    # Only over the widget, only on the Home Screen. Paused: without a graphics card, the equalizer slows the whole emulator down.
    music("pause")
    for what, go, back in (("the shade", "cmd statusbar expand-notifications", "cmd statusbar collapse"),
                           ("another app", "am start -W -a android.settings.SETTINGS", "input keyevent HOME"),
                           ("the app drawer", "input swipe 540 2100 540 700 200", "input keyevent HOME")):
        sh(go)
        for _ in range(4):  # a busy launcher misses the swipe: the light drawer must be over the dark wallpaper
            if what != "the app drawer" or (time.sleep(1.5) or sum(screen().getpixel((540, 1300)))) > 300: break
            sh(go)
        else: fail("the app drawer does not open")
        start = time.time(); wait(what + ": the pad stays over it", lambda: not pad(), 4); print(f"PAD GONE, {what}: {time.time() - start:.1f} s")
        time.sleep(1); sh(back); wait(what + ": no pad when back", lambda: pad() == card, 8)
    # A long press is still the launcher's.
    wait("no pad before the long press", home_widget, 40)
    sh(f"input swipe {x} {y} {x} {y} 700"); time.sleep(3); shot("long-press")
    if pad(): fail("the pad is in the way after a long press")
    if not find(r'(?i)resize|widget settings|reconfigure|text="Remove"'): fail("a long press did not reach the launcher")
    sh("input keyevent HOME"); time.sleep(11); wait("no pad after a long press", home_widget, 40)
    track(1, "long press")
    late = sorted(int(n) for n in re.findall(r"felt after (\d+) ms", sh("logcat -d -s MusicWidget")))
    print(f"FELT AFTER: {late[len(late) // 2]} ms, at worst {late[-1]} ms")
    print("GESTURES WORK")

    # The phone kills the app in the background. Then the launcher restarts.
    adb("root"); time.sleep(2); adb("wait-for-device")
    music("pause"); sh("settings put secure accessibility_enabled 0; settings put secure enabled_accessibility_services none"); time.sleep(1)
    kill = lambda: sh("kill -9 $(pidof local.musicwidget)")
    kill(); tap(card); wait("killed, without gestures: a tap did nothing", playing, 8)
    sh("settings put secure enabled_accessibility_services local.musicwidget/local.musicwidget.Touch; settings put secure accessibility_enabled 1")
    wait("no pad", pad); kill(); start = time.time(); time.sleep(1)  # the dead app's pad may still be listed
    wait("killed: the pad did not come back", lambda: pad() == card, 60)
    print(f"KILLED, BACK IN {time.time() - start:.1f} s"); time.sleep(1); skip(-.7, 2, "killed"); wait("killed: the cover does not follow", lambda: shows(BLUE))
    sh("am crash com.google.android.apps.nexuslauncher; kill -9 $(pidof com.google.android.apps.nexuslauncher)"); time.sleep(6)
    wait("launcher restarted: widget lost", home_widget, 40); track(2, "launcher restarted")
    sh("logcat -b crash -c")  # that crash was ours

    # Another resolution, then a larger display size.
    for size, density, name in (("720x1600", 280, "resolution"), ("1080x2400", 500, "display-size"), ("1080x2400", 420, "normal")):
        sh(f"wm size {size}; wm density {density}"); time.sleep(8)
        wait(f"{name}: widget lost", home_widget, 40); time.sleep(1); shot(name)
        if abs((card[2] - card[0]) - (card[3] - card[1])) > 2: fail(f"{name}: not a square, {card}")
        wait(f"{name}: wrong cover", lambda: shows(BLUE)); skip(.7, 1, name + " swipe"); skip(-.7, 2, name + " swipe back")
    if slow: fail("; ".join(slow))

def settings():
    """The settings, scrolled down. Paused: Android waits for a still screen to tell what is on it."""
    music("pause")
    sh("am start -W -n local.musicwidget/.SettingsActivity"); time.sleep(2); sh("input swipe 50 1900 50 500 400; input swipe 50 1900 50 500 400"); time.sleep(1)
def home(what): wait(what + ": widget lost", home_widget, 40); music("play"); time.sleep(1)
def style(name, shot_name=None):
    settings(); tap(wait(f"no {name} switch", lambda: find(f'text="{name}"'))); time.sleep(2)
    if shot_name: shot(shot_name)
    home(name)
def edge(px):
    """Where these pixels go from dark to light, clear of the rim."""
    n = len(px); mid = px[n // 6:-n // 6]; half = (min(mid) + max(mid)) / 2
    if max(mid) - min(mid) < 20: fail(f"the wallpaper does not show: {min(mid)} to {max(mid)}")
    return next(i for i, v in enumerate(px) if i >= n // 6 and v > half)

def looks():
    sh("cmd uimode night yes"); time.sleep(4)
    wait("dark mode: widget lost", home_widget, 40); wait("dark mode: wrong cover", lambda: shows(RED)); swipe(0, -.7); time.sleep(2); shot("dark-info")
    sh("cmd uimode night no"); time.sleep(4); wait("light mode: widget lost", home_widget, 40); time.sleep(1); shot("light-info")
    swipe(0, .7); time.sleep(2)

    style("Coloré"); wait("Coloré: wrong cover", lambda: shows(RED)); skip(-.7, 2, "Coloré swipe")
    tap(card); wait("Coloré: a tap did not pause", paused, 8); time.sleep(2); shot("color-paused"); tap(card)
    style("Liquid Glass", "glass-settings"); shot("glass-no-wallpaper"); skip(.7, 1, "glass swipe, no wallpaper")
    sh("appops set --uid local.musicwidget MANAGE_EXTERNAL_STORAGE allow"); time.sleep(1)
    if sh("getprop ro.build.version.sdk").strip() in ("34", "35"):  # wants the photos too
        settings(); tap(wait("no wallpaper button", lambda: find(id("wallpaper"))))
        tap(wait("Android does not ask for the photos", lambda: find('text="Allow all"'))); time.sleep(2)
    settings()
    if not find(id("transparency")) or find(id("wallpaper")): fail("access given, still asked")
    home("glass"); time.sleep(2); shot("glass")
    # The glass must show what is really behind it: two edges of the wallpaper go straight through the widget.
    b = card
    for w, h in ((1080, 2400), (2160, 2400)):
        x, y = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2
        x = ((x - 540) / 1.1 + 540 + page / 3 * (w - 1080)) / w; y = ((y - 1200) / 1.1 + 1200) / h
        sh(f"{FAKE} --es wallpaper {w}x{h} --ef x {x:.4f} --ef y {y:.4f}"); time.sleep(6)
        settings(); end = time.time() + 30
        while bool(find(id("page"))) != (w > 1080):
            if time.time() > end: fail(f"wallpaper {w}x{h}: the page is asked {w <= 1080}")
            print("WALLPAPER NOT READ YET"); sh("input keyevent HOME"); time.sleep(3); settings()
        if w > 1080: tap(find(id(f"page{page + 1}"))); time.sleep(2); shot("glass-page")
        home("wallpaper")
        for a, z in ((800, 300), (300, 800)): sh(f"input swipe {a} 1700 {z} 1700 300"); time.sleep(1)  # some launchers place a new wallpaper only then
        home("wallpaper"); time.sleep(2); im = shot(f"glass-wallpaper-{w}")
        across, down = range(b[0], b[2]), range(b[1], b[3])
        low, right = b[1] + (b[3] - b[1]) * 3 // 4, b[0] + (b[2] - b[0]) * 3 // 4
        real = edge([im.getpixel((i, b[1] - 20))[0] for i in across]), edge([im.getpixel((b[0] - 20, i))[1] for i in down])
        seen = edge([im.getpixel((i, low))[0] for i in across]), edge([im.getpixel((right, i))[1] for i in down])
        print(f"GLASS {w}x{h} page {page}: wallpaper edges at {real}, in the glass at {seen}")
        if max(abs(real[0] - seen[0]), abs(real[1] - seen[1])) > 12: fail("the glass does not line up with the wallpaper")
    skip(-.7, 2, "glass swipe"); im = shot("glass-blue")
    if min(at(im, .53, .5)) > 240: fail("the arrows stay on the glass")
    style("Nothing"); wait("Nothing: wrong cover", lambda: shows(BLUE))
    # Apple Music closed: the note.
    sh("am force-stop com.apple.android.music"); time.sleep(4); im = shot("music-closed")
    if shows(BLUE): fail("the cover stays with Apple Music closed")

{"gestures": gestures, "looks": looks}[PART]()
print("E2E PASSED")
