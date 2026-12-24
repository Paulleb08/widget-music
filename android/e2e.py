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
    print("CARDS:", re.findall(r"(\S+) +\d+ +\d+ W ImageView: Unable to open content: content://local.musicwidget.swipe/(\S+)", sh("logcat -d"))[-60:])
    print("CRASHES:", sh("logcat -d -b crash")[-5000:])
    print("LOG:", sh("logcat -d | grep -i -E 'musicwidget|AppWidgetService|fakemusic|wallpaper' | grep -v -E 'swipe/|InfoDumper|WindowManager|CoreBack' | tail -80"))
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

page = 0  # of the Home Screen, where the widget is
def home_widget():
    global page
    sh("input keyevent HOME"); time.sleep(1.5); sh("input keyevent HOME"); time.sleep(1)  # the second goes to the first page
    for page in range(3):
        b = find(id("cover"))
        if b: return b
        w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
        sh(f"input swipe {int(w * .85)} {h // 2} {int(w * .1)} {h // 2} 200"); time.sleep(1)

def bar():
    """How much of the progress bar is filled, on the light card."""
    b = find(id("progress")); y = (b[1] + b[3]) // 2
    im = Image.open(__import__("io").BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("L")
    return sum(im.getpixel((x, y)) < 70 for x in range(b[0], b[2])) / (b[2] - b[0])

def finger(x, y, dx, ms, hz):
    """A finger that speeds up then slows down, seen hz times a second, as a phone's screen reports it."""
    n = max(2, round(ms * hz / 1000)); out = ["type= raw events", "count= 1", "speed= 1.0", "start data >>", "UserWait(1500)"]  # monkey itself starting would slow the launcher down
    def at(i, action):
        s = i / n; out.append(f"DispatchPointer(1000,{1000 + int(1000 * i / hz)},{action},{x + dx * s * s * (3 - 2 * s):.1f},{y},1,1,0,1,1,0,0)")
    at(0, 0)
    for i in range(1, n + 1): out.append(f"UserWait({1000 // hz})"); at(i, 2)
    at(n, 1)
    open("finger.txt", "w").write("\n".join(out) + "\n"); adb("push", "finger.txt", "/data/local/tmp/finger.txt")
    return sh("monkey -f /data/local/tmp/finger.txt 1")

def swipe(share, ms=200, hz=60):
    """A sideways swipe across this share of the widget, to the right if positive."""
    b = find(id("card")); w = b[2] - b[0]
    return finger((b[0] + b[2]) / 2 - w * share / 2, (b[1] + b[3]) // 2, w * share, ms, hz)

def track(n, what):
    """The player gets to track n, and stays there: a redraw must never count as a swipe."""
    wait(f"{what}: not on track {n} but {player()[1]}", lambda: player()[1] == f"Track {n}", 8)
    time.sleep(3)
    if player()[1] != f"Track {n}": fail(f"{what}: went on to {player()[1]} by itself")

lost = 0
def skip(share, n, what, ms=300):
    """A swipe that must get to track n. One the launcher took is tried again, and counted: see the end."""
    global lost
    before = player()[1]; swipe(share, ms); end = time.time() + 5
    while player()[1] == before and time.time() < end: time.sleep(.3)
    if player()[1] == before: lost += 1; print("LOST:", what); swipe(share, ms)
    track(n, what)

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

tap(find(id("card"))); wait("a tap did not pause", lambda: player()[0] in PAUSED, 8); time.sleep(1); shot("paused")
tap(find(id("card"))); wait("a tap did not play", lambda: player()[0] in PLAYING, 8)
track(1, "taps")
skip(-.7, 2, "swipe left")
wait("the new cover does not show", lambda: shows(BLUE)); shot("home-blue")
for text in ("Track 2", "Artist"):
    if not find(f'text="{text}"'): fail(text + " is not written on the widget")
skip(.7, 1, "swipe right")
swipe(-.1); track(1, "tiny swipe")
skip(-.7, 2, "slow swipe", 400); skip(.7, 1, "swipe back")
def steady(share, ms):
    """The same at a steady speed, as a finger already moving when it lands: harsher."""
    b = find(id("card")); y = (b[1] + b[3]) // 2; d = int((b[2] - b[0]) * share / 2); x = (b[0] + b[2]) // 2
    sh(f"input swipe {x - d} {y} {x + d} {y} {ms}")
# On a screen of the same size in dp but with a quarter of the pixels: drawing by software, the emulator shows 1080x2400
# at 10 to 20 images a second, when a phone shows 60 to 120.
sh("wm size 540x1200; wm density 210"); time.sleep(8); wait("small screen: widget lost", home_widget, 40); time.sleep(3)
slow = []  # fails at the end, so that the rest is tested too
sh("dumpsys gfxinfo com.google.android.apps.nexuslauncher reset")
for how, ms in ((swipe, 300), (swipe, 200), (swipe, 100), (steady, 400), (steady, 250), (steady, 150)):
    before, done = player()[1], 0
    for _ in range(6):
        how(-.7, ms); time.sleep(2.5)
        done += player()[1] != before; before = player()[1]
    print(f"SWIPES {how.__name__} {ms} ms: {done} of 6")
    if how is swipe and ms >= 200 and done < 5: slow.append(f"only {done} of 6 swipes of {ms} ms worked")
print("LAUNCHER FRAMES:", " / ".join(re.findall(r"(?:Total frames|Janky frames|\d+th percentile|\d+th gpu percentile): [^\n]+", sh("dumpsys gfxinfo com.google.android.apps.nexuslauncher"))[:8]))
sh("wm size 1080x2400; wm density 420"); time.sleep(8); wait("big screen: widget lost", home_widget, 40); time.sleep(3)
while player()[1] != "Track 1": swipe(-.7, 200); time.sleep(3)
b = find(id("card")); x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
sh(f"input swipe {x} {y} {x + 5} {y + 3} 90"); wait("a tap that trembles did not pause", lambda: player()[0] in PAUSED, 8)
tap(b); wait("a tap did not play again", lambda: player()[0] in PLAYING, 8)
skip(-.7, 2, "first of two"); skip(-.7, 3, "second of two")
if player()[0] not in PLAYING: fail("a swipe also paused")
skip(.7, 2, "back"); a = bar(); time.sleep(14); z = bar()
print(f"PROGRESS: {a:.2f} then {z:.2f}")
if not .3 < a < z - .05: fail("the progress bar does not follow the track")
print("TAP AND SWIPES WORK")

# The phone kills the app in the background: the widget must still answer. Then the launcher restarts.
adb("root"); time.sleep(2); adb("wait-for-device")
def kill():
    for _ in range(3):
        sh("kill -9 $(pidof local.musicwidget)"); time.sleep(.3)
kill(); skip(-.7, 3, "killed"); print("KILLED, SWIPE WORKED")
wait("after being killed, the cover does not follow", lambda: shows(GREEN)); shot("after-kill")
kill(); tap(find(id("card"))); wait("after being killed, a tap did nothing", lambda: player()[0] in PAUSED, 8)
tap(find(id("card"))); wait("after being killed, a tap did not play", lambda: player()[0] in PLAYING, 8)
sh("am crash com.google.android.apps.nexuslauncher; kill -9 $(pidof com.google.android.apps.nexuslauncher)"); time.sleep(6)
wait("launcher restarted: widget lost", home_widget, 40); track(3, "launcher restarted")
sh("logcat -b crash -c")  # that crash was ours

# Another resolution, then a larger display size.
for size, density, name in (("720x1600", 280, "resolution"), ("1080x2400", 500, "display-size"), ("1080x2400", 420, "normal")):
    sh(f"wm size {size}; wm density {density}"); time.sleep(8)
    wait(f"{name}: widget lost", home_widget, 40)
    wait(f"{name}: wrong cover", lambda: shows(GREEN)); track(3, name)
    skip(.7, 2, name + " swipe"); skip(-.7, 3, name + " swipe back"); shot(name)

sh("cmd uimode night yes"); time.sleep(4)
wait("dark mode: widget lost", home_widget, 40); wait("dark mode: wrong cover", lambda: shows(GREEN)); shot("dark")
sh("cmd uimode night no"); time.sleep(4); wait("light mode: widget lost", home_widget, 40)

# The two other styles.
def settings():
    """The settings, scrolled down."""
    sh("am start -W -n local.musicwidget/.SettingsActivity"); time.sleep(2); sh("input swipe 50 1900 50 900 400"); time.sleep(1)
def style(name, shot_name=None):
    sh("am start -W -n local.musicwidget/.SettingsActivity")
    tap(wait(f"no {name} switch", lambda: find(f'text="{name}"'))); time.sleep(2)
    if shot_name: shot(shot_name)
    wait(f"{name}: widget lost", home_widget, 40)
style("Coloré"); wait("Coloré: wrong cover", lambda: shows(GREEN)); track(3, "Coloré")
skip(-.7, 1, "Coloré swipe"); tap(find(id("card"))); wait("Coloré: a tap did not pause", lambda: player()[0] in PAUSED, 8)
time.sleep(1); shot("color-paused"); tap(find(id("card")))
style("Liquid Glass", "glass-settings"); shot("glass-no-wallpaper")
sh("appops set --uid local.musicwidget MANAGE_EXTERNAL_STORAGE allow"); time.sleep(1)
if sh("getprop ro.build.version.sdk").strip() in ("34", "35"):  # wants the photos too
    settings(); tap(wait("no wallpaper button", lambda: find(id("wallpaper"))))
    tap(wait("Android does not ask for the photos", lambda: find('text="Allow all"'))); time.sleep(2)
style("Liquid Glass", "glass-allowed")
settings()
if not find(id("transparency")) or find(id("wallpaper")): fail("access given, still asked")
wait("glass: widget lost", home_widget, 40)
tap(find(id("card"))); time.sleep(3); shot("glass"); tap(find(id("card")))
saved = sh("run-as local.musicwidget cat shared_prefs/settings.xml"); b = find(id("card"))
places = {int(i): float(v) for i, v in re.findall(r'name="left(\d+)" value="([\d.-]+)"', saved)}, {int(i): float(v) for i, v in re.findall(r'name="top(\d+)" value="([\d.-]+)"', saved)}
print("PLACE:", places, "card", b)
if not places[0] or any(abs(v * 1080 - b[0]) > 6 for v in places[0].values()) or any(abs(v * 2400 - b[1]) > 6 for v in places[1].values()):
    fail("the glass does not know where the widget is")
def edge(px):
    """Where these pixels go from dark to light, clear of the rim."""
    n = len(px); mid = px[n // 6:-n // 6]; half = (min(mid) + max(mid)) / 2
    if max(mid) - min(mid) < 20: fail(f"the wallpaper does not show: {min(mid)} to {max(mid)}")
    return next(i for i, v in enumerate(px) if i >= n // 6 and v > half)

# The glass must show what is really behind it: two edges of the wallpaper go straight through the widget.
for w, h in ((1080, 2400), (2160, 2400)):
    x, y = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2
    x = ((x - 540) / 1.1 + 540 + page / 3 * (w - 1080)) / w; y = ((y - 1200) / 1.1 + 1200) / h
    sh(f"am start-foreground-service -n com.apple.android.music/local.fakemusic.FakeMusic --es wallpaper {w}x{h} --ef x {x:.4f} --ef y {y:.4f}"); time.sleep(6)
    settings(); end = time.time() + 30
    while bool(find(id("page"))) != (w > 1080):
        if time.time() > end: fail(f"wallpaper {w}x{h}: the page is asked {w <= 1080}")
        print("WALLPAPER NOT READ YET"); sh("input keyevent HOME"); time.sleep(3); settings()
    if w > 1080: tap(find(id(f"page{page + 1}"))); time.sleep(2); shot("glass-page")
    wait("wallpaper: widget lost", home_widget, 40); time.sleep(3); im = shot(f"glass-wallpaper-{w}")
    across, down = range(b[0], b[2]), range(b[1], b[3])
    low, right = b[1] + (b[3] - b[1]) * 3 // 4, b[0] + (b[2] - b[0]) * 3 // 4
    real = edge([im.getpixel((i, b[1] - 20))[0] for i in across]), edge([im.getpixel((b[0] - 20, i))[1] for i in down])
    seen = edge([im.getpixel((i, low))[0] for i in across]), edge([im.getpixel((right, i))[1] for i in down])
    print(f"GLASS {w}x{h} page {page}: wallpaper edges at {real}, in the glass at {seen}")
    if max(abs(real[0] - seen[0]), abs(real[1] - seen[1])) > 12: fail("the glass does not line up with the wallpaper")
skip(-.7, 2, "glass swipe"); shot("glass-blue")
style("Nothing")

# Apple Music closed: the note.
sh("am force-stop com.apple.android.music"); time.sleep(3); shot("music-closed")
if not find(id("note")): fail("no note with Apple Music closed")
print("SWIPES LOST:", lost)
if slow: fail("; ".join(slow))
if lost > 2: fail(f"{lost} swipes lost")
print("E2E PASSED")
