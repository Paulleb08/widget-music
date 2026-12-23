"""CI, on the emulator: puts the widget on the real Home Screen from the app's button and uses it with a player."""
import re, subprocess, sys, time
from PIL import Image

def adb(*a, binary=False):
    out = subprocess.run(["adb", *a], capture_output=True).stdout
    return out if binary else out.decode(errors="replace")

def sh(cmd): return adb("shell", cmd)

shots = 0
def shot(name):
    global shots
    shots += 1
    path = f"e2e-{shots:02d}-{name}.png"
    open(path, "wb").write(adb("exec-out", "screencap", "-p", binary=True))
    return Image.open(path).convert("RGB")

def fail(msg):
    shot("FAIL")
    print("CRASHES:", sh("logcat -d -b crash")[-5000:])
    print("LOG:", sh("logcat -d | grep -i -E 'musicwidget|AppWidgetService|fakemusic' | tail -60"))
    print("PLAYER:", player())
    sys.exit("FAIL: " + msg)

def find(pattern):
    """Bounds of the first node on screen whose XML matches."""
    xml = sh("uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml")
    for node in re.findall(r"<node [^>]*>", xml):
        if re.search(pattern, node):
            return [int(n) for n in re.findall(r"\d+", re.search(r'bounds="([^"]*)"', node)[1])]

def wait(what, check, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        r = check()
        if r: return r
        time.sleep(0.5)
    fail(what)

def tap(b): sh(f"input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}")
def id(name): return rf'resource-id="local.musicwidget:id/{name}"'

def player():
    s = sh("dumpsys media_session")
    s = s[s.find("com.apple.android.music"):]
    state = re.search(r"state=PlaybackState \{state=(\w+)\(?(\d*)", s)
    title = re.search(r"description=(Track \d)", s)
    return (state and (state[2] or state[1])), (title and title[1])
PLAYING, PAUSED = ("3", "PLAYING"), ("2", "PAUSED")

RED, BLUE, GREEN = (229, 57, 53), (30, 136, 229), (67, 160, 71)
def shows(color):
    b = find(id("cover"))
    if not b: return False
    side = min(b[2] - b[0], b[3] - b[1])
    im = Image.open(__import__("io").BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")
    cx, cy = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    p = im.getpixel((cx - int(side * .4), cy))
    return all(abs(x - y) < 14 for x, y in zip(p, color))

def home_widget():
    sh("input keyevent HOME"); time.sleep(1)
    for _ in range(3):
        b = find(id("cover"))
        if b: return b
        w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
        sh(f"input swipe {int(w * .85)} {h // 2} {int(w * .1)} {h // 2} 200"); time.sleep(1)

def bar():
    """How much of the progress bar is filled, on the light card."""
    b = find(id("progress")); y = (b[1] + b[3]) // 2
    im = Image.open(__import__("io").BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("L")
    return sum(im.getpixel((x, y)) < 70 for x in range(b[0], b[2])) / (b[2] - b[0])

def controls_inside():
    c = find(id("card")) or find(id("cover")); side = min(c[2] - c[0], c[3] - c[1])
    cx, cy = (c[0] + c[2]) / 2, (c[1] + c[3]) / 2
    bs = [wait(n + " missing", lambda: find(id(n))) for n in ("prev", "playpause", "next", "settings")]
    for b in bs:
        if max(abs(b[0] - cx), abs(b[2] - cx), abs(b[1] - cy), abs(b[3] - cy)) > side / 2 + 2: fail(f"button outside the square: {b} in {c}")
    share = (max(b[2] for b in bs) - min(b[0] for b in bs)) / side
    print(f"CONTROLS: {share:.2f} of a {side}px square, widget {c}")
    if share < .75: fail("buttons too small for the widget")

# A phone-like screen.
sh("wm size 1080x2400; wm density 420"); time.sleep(5)
sh("am start-foreground-service -n com.apple.android.music/local.fakemusic.FakeMusic"); time.sleep(2)
print("PLAYER:", player())
sh("am start -W -n local.musicwidget/.SettingsActivity")
wait("no Nothing switch", lambda: find('text="Nothing"')); time.sleep(1)
shot("app")
tap(wait("no add button", lambda: find('text="Ajouter')))
b = wait("the launcher did not offer to add the widget", lambda: find(r'(?i)text="Add (to home screen|automatically|widget)?"|text="Add"'))
shot("add-dialog"); tap(b); time.sleep(3)
wait("the widget is not on the Home Screen", home_widget, 40)
wait("the widget does not show the first cover", lambda: shows(RED)); shot("home-red")
print("ADDED AND SHOWS THE COVER")

tap(find(id("cover"))); controls_inside(); shot("controls")
tap(find(id("playpause"))); wait("pause did nothing", lambda: player()[0] in PAUSED, 8)
tap(find(id("playpause"))); wait("play did nothing", lambda: player()[0] in PLAYING, 8)
tap(find(id("next"))); wait("next did nothing", lambda: player()[1] == "Track 2", 8)
tap(find(id("cover")))
wait("the new cover does not show", lambda: shows(BLUE)); shot("home-blue")
for text in ("Track 2", "Artist"):
    if not find(f'text="{text}"'): fail(text + " is not written on the widget")
a = bar(); time.sleep(8); z = bar()
print(f"PROGRESS: {a:.2f} then {z:.2f}")
if not .3 < a < z - .05: fail("the progress bar does not follow the track")
print("BUTTONS WORK")

# The phone kills the app in the background: the buttons and the cover must still follow.
tap(find(id("cover"))); wait("controls did not open", lambda: find(id("next")))
adb("root"); time.sleep(2); adb("wait-for-device")
for _ in range(3):
    sh("kill -9 $(pidof local.musicwidget)"); time.sleep(.3)
t = time.time(); tap(find(id("next")))
wait("after being killed, next did nothing", lambda: player()[1] == "Track 3", 8)
print(f"KILLED, NEXT WORKED IN {time.time() - t:.1f}s")
tap(find(id("cover")))
wait("after being killed, the cover does not follow", lambda: shows(GREEN)); shot("after-kill")

# Another resolution, then a larger display size.
for size, density, name in (("720x1600", 280, "resolution"), ("1080x2400", 500, "display-size")):
    sh(f"wm size {size}; wm density {density}"); time.sleep(8)
    wait(f"{name}: widget lost", home_widget, 40)
    wait(f"{name}: wrong cover", lambda: shows(GREEN))
    tap(find(id("cover"))); wait("controls did not open", lambda: find(id("next")))
    controls_inside(); shot(name)
    tap(find(id("cover"))); time.sleep(1)

# Dark mode, then the gear and the cover-only style.
sh("cmd uimode night yes"); time.sleep(4)
wait("dark mode: widget lost", home_widget, 40); wait("dark mode: wrong cover", lambda: shows(GREEN)); shot("dark")
sh("cmd uimode night no"); time.sleep(4); wait("light mode: widget lost", home_widget, 40)
tap(find(id("cover"))); tap(wait("no gear", lambda: find(id("settings"))))
tap(wait("no Coloré switch", lambda: find('text="Coloré"'))); time.sleep(1)
wait("Coloré: widget lost", home_widget, 40)
controls_inside(); shot("color")
sh("am start -W -n local.musicwidget/.SettingsActivity")
tap(wait("no Nothing switch", lambda: find('text="Nothing"'))); time.sleep(1); home_widget()

# Apple Music closed: the note, no dead buttons.
sh("am force-stop com.apple.android.music"); time.sleep(3); shot("music-closed")
if find(id("next")): fail("buttons still shown with Apple Music closed")
if not find(id("note")): fail("no note with Apple Music closed")
print("E2E PASSED")
