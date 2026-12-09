import SwiftUI

let music = "com.apple.Music"
// Set once the window exists: fits it to the widget's new size, keeping its top-left corner.
var fitWindow: () -> Void = {}
// Mouse position and window origin when the current drag started.
var dragStart: (mouse: NSPoint, origin: NSPoint)?
// Playlist covers are kept here so the playlists still show while Music is closed.
let coverDir: URL = {
    let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("local.musicwidget")
    try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    return dir
}()

func osa(_ source: String, timeout: Int = 3) -> NSAppleEventDescriptor? {
    var error: NSDictionary?
    // A busy Music would otherwise block the widget for the default 2-minute AppleEvent timeout.
    let script = "with timeout of \(timeout) seconds\n\(source)\nend timeout"
    let result = NSAppleScript(source: script)?.executeAndReturnError(&error)
    if let error { NSLog("MusicWidget AppleScript error: %@", error) }
    return error == nil ? result : nil
}

// Never script Music when it isn't running: AppleScript would launch it.
func musicIsRunning() -> Bool {
    !NSRunningApplication.runningApplications(withBundleIdentifier: music).isEmpty
}

// Music's persistent IDs are hex strings; anything else must never reach a script.
func isMusicID(_ id: String) -> Bool {
    !id.isEmpty && id.allSatisfy(\.isHexDigit)
}

// The wallpaper's average color under `frame`, as Apple's glass widgets take it. nil when it can't be read.
func wallpaperTint(under frame: NSRect) -> NSColor? {
    guard let screen = NSScreen.screens.first(where: { $0.frame.intersects(frame) }),
          let url = NSWorkspace.shared.desktopImageURL(for: screen) else {
        NSLog("MusicWidget wallpaper: no wallpaper file for this screen")
        return nil
    }
    guard let image = NSImage(contentsOf: url)?.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
        NSLog("MusicWidget wallpaper: cannot read %@", url.path)
        return nil
    }
    // shortcut: assumes the wallpaper fills the screen (macOS's default); "fit" or "tile" give a slightly off tint.
    let sf = screen.frame
    let scale = max(sf.width / Double(image.width), sf.height / Double(image.height))
    let dx = (Double(image.width) * scale - sf.width) / 2, dy = (Double(image.height) * scale - sf.height) / 2
    let rect = CGRect(x: (frame.minX - sf.minX + dx) / scale, y: (sf.maxY - frame.maxY + dy) / scale,
                      width: frame.width / scale, height: frame.height / scale)
    let side = 8
    guard let crop = image.cropping(to: rect.integral),
          let ctx = CGContext(data: nil, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                              space: CGColorSpace(name: CGColorSpace.sRGB)!,
                              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
    ctx.interpolationQuality = .high
    ctx.draw(crop, in: CGRect(x: 0, y: 0, width: side, height: side))
    guard let data = ctx.data?.bindMemory(to: UInt8.self, capacity: side * side * 4) else { return nil }
    var sum = [0.0, 0.0, 0.0]
    for i in 0..<side * side { for c in 0..<3 { sum[c] += Double(data[i * 4 + c]) } }
    let n = Double(side * side) * 255
    let average = NSColor(srgbRed: sum[0] / n, green: sum[1] / n, blue: sum[2] / n, alpha: 1)
    NSLog("MusicWidget wallpaper: %@ -> %d %d %d", url.path, Int(sum[0] / n * 255), Int(sum[1] / n * 255), Int(sum[2] / n * 255))
    return average
}

// Like Apple's widgets, keep desktop icons from hiding under the widget: Finder moves each one
// to the nearest free spot. Finder's positions start at the main screen's top left and mark icon centers.
func clearDesktopIcons(from frame: NSRect) {
    guard let main = NSScreen.screens.first else { return }
    let script = """
    tell application "Finder"
        set ps to desktop position of every item of desktop
        set ns to name of every item of desktop
    end tell
    set out to ""
    repeat with k from 1 to count of ns
        set out to out & (item 1 of item k of ps) & tab & (item 2 of item k of ps) & tab & (item k of ns) & linefeed
    end repeat
    return out
    """
    guard let text = osa(script)?.stringValue else { return }
    var icons = text.split(separator: "\n").compactMap { line -> (at: NSPoint, name: String)? in
        let f = line.components(separatedBy: "\t")
        guard f.count == 3, let x = Double(f[0]), let y = Double(f[1]) else { return nil }
        return (NSPoint(x: x, y: y), f[2])
    }
    let top = main.frame.maxY
    // The widget plus room for an icon and its name.
    let widget = NSRect(x: frame.minX, y: top - frame.maxY, width: frame.width, height: frame.height)
        .insetBy(dx: -45, dy: -50)
    let vf = main.visibleFrame
    let usable = NSRect(x: vf.minX, y: top - vf.maxY, width: vf.width, height: vf.height).insetBy(dx: 50, dy: 50)
    for k in icons.indices where widget.contains(icons[k].at) {
        let start = icons[k].at
        var spots: [NSPoint] = []
        for i in -12...12 { for j in -8...8 { spots.append(NSPoint(x: start.x + Double(i) * 100, y: start.y + Double(j) * 110)) } }
        let free = spots.filter { s in
            usable.contains(s) && !widget.contains(s)
                && icons.indices.allSatisfy { $0 == k || abs(icons[$0].at.x - s.x) >= 90 || abs(icons[$0].at.y - s.y) >= 100 }
        }
        guard let spot = free.min(by: { hypot($0.x - start.x, $0.y - start.y) < hypot($1.x - start.x, $1.y - start.y) })
        else { continue }
        let name = icons[k].name.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"")
        _ = osa("tell application \"Finder\" to set desktop position of item \"\(name)\" of desktop to {\(Int(spot.x)), \(Int(spot.y))}")
        icons[k].at = spot
    }
}

struct Playlist: Identifiable {
    let id: String
    let name: String
    let cover: NSImage?
}

final class NowPlaying: ObservableObject {
    @Published var title = ""
    @Published var artist = ""
    @Published var playing = false
    @Published var cover: NSImage?
    // Every user playlist as [persistent ID, name, favorited], cached for when Music is closed.
    @Published var allPlaylists = (UserDefaults.standard.array(forKey: "allPlaylists") as? [[String]] ?? [])
        .filter { $0.count == 3 && isMusicID($0[0]) }
    // Playlists picked in the settings menu; empty means "show the favorited ones".
    @Published var chosen = (UserDefaults.standard.stringArray(forKey: "chosen") ?? []).filter(isMusicID)
    @Published var playlists: [Playlist] = []  // the ones on the widget, at most 4
    // Not @State: its macro plugin ships only with full Xcode, not the Command Line Tools.
    @Published var hover = false
    // The wallpaper's color under the widget, for the Liquid Glass look.
    @Published var tint = NSColor(srgbRed: 0.31, green: 0.33, blue: 0.4, alpha: 1)  // until the wallpaper is read
    private var coverKey = ""
    private var playlistsLoaded = Date.distantPast

    init() {
        // Music broadcasts on every track/state change, so no polling is needed.
        DistributedNotificationCenter.default().addObserver(
            forName: .init("com.apple.Music.playerInfo"), object: nil, queue: .main
        ) { [weak self] note in
            // "Stopped" is also sent on quit; scripting Music then would relaunch it.
            self?.refresh(stopped: note.userInfo?["Player State"] as? String == "Stopped")
        }
        updateShown()
        refresh()
    }

    func send(_ command: String) {
        guard musicIsRunning() else { return }
        _ = osa("tell application id \"\(music)\" to \(command)")
    }

    // Opens Music if needed and plays the playlist in random order. A freshly launched Music
    // ignores or rejects commands for a few seconds, so retry until it accepts one.
    func shuffle(_ id: String, triesLeft: Int = 15) {
        guard isMusicID(id) else { return }
        let done = osa("""
        tell application id "\(music)"
            set shuffle enabled to true
            play (first user playlist whose persistent ID is "\(id)")
            if player state is not playing then error "not playing yet"
        end tell
        """, timeout: 5) != nil
        if !done, triesLeft > 0 {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) { self.shuffle(id, triesLeft: triesLeft - 1) }
        }
    }

    private func refresh(stopped: Bool = false) {
        let running = !stopped && musicIsRunning()
        if running { loadPlaylists() }
        let script = """
        tell application id "\(music)"
            if player state is stopped then return ""
            return (name of current track) & linefeed & (artist of current track) & linefeed & (player state as text) & linefeed & (persistent ID of current track)
        end tell
        """
        let parts = running ? (osa(script)?.stringValue ?? "").components(separatedBy: "\n") : []
        guard parts.count == 4 else {
            title = ""; artist = ""; playing = false; cover = nil; coverKey = ""
            return
        }
        title = parts[0]
        artist = parts[1]
        playing = parts[2] == "playing"
        let key = parts[3]
        if key != coverKey {
            coverKey = key
            loadCover(key: key)
        }
    }

    private func loadCover(key: String, triesLeft: Int = 5) {
        cover = osa("tell application id \"\(music)\" to get raw data of artwork 1 of current track")
            .flatMap { NSImage(data: $0.data) }
        // Music often has no artwork yet when a streamed track starts: try again a few times.
        if cover == nil, triesLeft > 0 {
            DispatchQueue.main.asyncAfter(deadline: .now() + 2) {
                if self.coverKey == key, musicIsRunning() { self.loadCover(key: key, triesLeft: triesLeft - 1) }
            }
        }
    }

    private func updateShown() {
        let names = Dictionary(allPlaylists.map { ($0[0], $0[1]) }, uniquingKeysWith: { first, _ in first })
        let ids = chosen.isEmpty ? allPlaylists.filter { $0[2] == "true" }.map { $0[0] } : chosen
        playlists = ids.prefix(4).compactMap { id in
            guard let name = names[id] else { return nil }
            return Playlist(id: id, name: name, cover: NSImage(contentsOf: coverDir.appendingPathComponent(id)))
        }
    }

    // Adds or removes a playlist from the widget (4 at most).
    func toggle(_ id: String) {
        if let i = chosen.firstIndex(of: id) {
            chosen.remove(at: i)
        } else if chosen.count < 4 {
            chosen.append(id)
        } else {
            return
        }
        UserDefaults.standard.set(chosen, forKey: "chosen")
        updateShown()
        if musicIsRunning() { loadCovers() }
    }

    // Music does not expose its pinned items to scripts: the widget shows the playlists picked in
    // its menu, or else the favorited ones.
    private func loadPlaylists() {
        guard Date().timeIntervalSince(playlistsLoaded) > 60 else { return }
        playlistsLoaded = Date()
        let script = """
        tell application id "\(music)"
            set out to ""
            repeat with p in (user playlists whose special kind is none)
                set out to out & (persistent ID of p) & tab & (name of p) & tab & (favorited of p as text) & linefeed
            end repeat
            return out
        end tell
        """
        guard let text = osa(script, timeout: 10)?.stringValue else { return }
        allPlaylists = text.split(separator: "\n").map { $0.components(separatedBy: "\t") }
            .filter { $0.count == 3 && isMusicID($0[0]) }
        UserDefaults.standard.set(allPlaylists, forKey: "allPlaylists")
        updateShown()
        loadCovers()
    }

    // Covers older than 10 minutes, or missing, are rebuilt.
    private func loadCovers() {
        for p in playlists {
            let file = coverDir.appendingPathComponent(p.id)
            let date = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
            if let date, Date().timeIntervalSince(date) < 600 { continue }
            guard let cover = playlistCover(p.id) else { continue }
            try? cover.data.write(to: file)
            // A cover Music has not loaded yet: date the stand-in in the past so the next load retries it.
            if !cover.done { try? FileManager.default.setAttributes([.modificationDate: Date.distantPast], ofItemAtPath: file.path) }
        }
        updateShown()
    }

    // Like Music's own playlist art: the covers of the first 4 different albums in a 2 x 2 mosaic,
    // or the first track's cover when there are fewer than 4 albums. `done` is false when a cover was missing.
    private func playlistCover(_ id: String) -> (data: Data, done: Bool)? {
        let playlist = "(first user playlist whose persistent ID is \"\(id)\")"
        let albumsScript = """
        tell application id "\(music)"
            set p to \(playlist)
            set n to count of tracks of p
            if n = 0 then return ""
            if n > 40 then set n to 40
            set AppleScript's text item delimiters to linefeed
            return (album of tracks 1 thru n of p) as text
        end tell
        """
        guard let albums = osa(albumsScript)?.stringValue?.components(separatedBy: "\n") else { return nil }
        var seen = Set<String>()
        var picks = albums.indices.filter { seen.insert(albums[$0]).inserted }.prefix(4).map { $0 + 1 }
        let wanted = picks.count < 4 ? 1 : 4
        if wanted == 1 { picks = [1] }
        let covers = picks.compactMap { i in
            osa("tell application id \"\(music)\" to get raw data of artwork 1 of track \(i) of \(playlist)")?.data
        }
        guard let first = covers.first else { return nil }
        guard covers.count == 4 else { return (first, covers.count == wanted) }
        let side = 600.0
        let mosaic = NSImage(size: NSSize(width: side, height: side))
        mosaic.lockFocus()
        for (k, data) in covers.enumerated() {
            NSImage(data: data)?.draw(in: NSRect(x: Double(k % 2) * side / 2, y: Double(1 - k / 2) * side / 2,
                                                width: side / 2, height: side / 2))
        }
        mosaic.unlockFocus()
        guard let png = mosaic.tiffRepresentation.flatMap({ NSBitmapImageRep(data: $0) })?
            .representation(using: .png, properties: [:]) else { return nil }
        return (png, true)
    }
}

// Apple's Liquid Glass (macOS 26), clear variant: the wallpaper shows through, bent at the edges.
// Before macOS 26, a blur of the wallpaper behind the window.
struct DesktopGlass: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView {
        #if compiler(>=6.2)
        if #available(macOS 26, *) {
            let glass = NSGlassEffectView()
            glass.style = .clear
            glass.cornerRadius = 22
            return glass
        }
        #endif
        let view = NSVisualEffectView()
        view.material = .hudWindow
        view.blendingMode = .behindWindow
        view.state = .active  // the widget's app is never frontmost
        return view
    }
    func updateNSView(_ view: NSView, context: Context) {}
}

struct Backdrop: ViewModifier {
    let colored: Bool
    let cover: NSImage?
    var behindWindow = false

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: 22, style: .continuous)
        if colored {
            content
                .background {
                    ZStack {
                        Color.black
                        if let cover {
                            Image(nsImage: cover).resizable().scaledToFill()
                                .blur(radius: 30).opacity(0.85)
                        }
                    }
                }
                .clipShape(shape)
                .environment(\.colorScheme, .dark)
        } else if behindWindow {
            content
                .background(DesktopGlass())
                .overlay(shape.strokeBorder(.white.opacity(0.35), lineWidth: 1))  // glass rim
        } else {
            #if compiler(>=6.2)
            if #available(macOS 26, *) {
                content.glassEffect(.regular, in: shape)
            } else {
                content.background(.ultraThinMaterial, in: shape)
            }
            #else
            content.background(.ultraThinMaterial, in: shape)
            #endif
        }
    }
}

struct WidgetView: View {
    @ObservedObject var np: NowPlaying
    @AppStorage("style") private var style = "glass"
    // Apple's desktop widget sizes on macOS 26, measured: small 164 x 164, large 344 x 344.
    @AppStorage("size") private var size = 344.0
    @AppStorage("locked") private var locked = false
    private var k: Double { size / 250 }
    private var glass: Bool { style != "color" }

    var body: some View {
        ZStack {
            if np.title.isEmpty && !np.playlists.isEmpty {
                playlistGrid
            } else if let image = np.cover {
                art(image)
            } else {
                Image(systemName: "music.note").font(.system(size: 60 * k)).foregroundStyle(.secondary)
            }
        }
        .frame(width: size, height: size)
        .overlay { controls.opacity(np.hover ? 1 : 0) }
        .modifier(Backdrop(colored: !glass, cover: np.cover, behindWindow: true))
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(np.title.isEmpty ? "Aucune lecture" : "\(np.title), \(np.artist)")
        .onHover { inside in withAnimation(.easeInOut(duration: 0.15)) { np.hover = inside } }
        .contextMenu { settings }  // right-click, like Apple's desktop widgets
        .onChange(of: size) { _ in DispatchQueue.main.async { fitWindow() } }
        // Moved by hand rather than with isMovableByWindowBackground, which is unreliable over SwiftUI content.
        .gesture(DragGesture(minimumDistance: 3)
            .onChanged { drag in
                guard !locked, let window = NSApp.windows.first(where: { $0 is Panel }) else { return }
                let mouse = NSEvent.mouseLocation
                // The gesture fires only after a few points of movement: start from where the press was.
                // (SwiftUI's y axis points down, the screen's up.)
                if dragStart == nil {
                    dragStart = (NSPoint(x: mouse.x - drag.translation.width, y: mouse.y + drag.translation.height),
                                 window.frame.origin)
                }
                let start = dragStart!
                window.setFrameOrigin(NSPoint(x: start.origin.x + mouse.x - start.mouse.x,
                                              y: start.origin.y + mouse.y - start.mouse.y))
            }
            .onEnded { _ in dragStart = nil; fitWindow() })
    }

    // Liquid Glass, like Apple's Photos widget: the cover in gray, screened over the wallpaper's color
    // (fitted on screenshots of both side by side). "Coloré" keeps the true colors.
    @ViewBuilder private func art(_ image: NSImage) -> some View {
        let cover = Image(nsImage: image).resizable().scaledToFill()
        if glass {
            ZStack {
                Color(nsColor: np.tint)
                cover.grayscale(1).blendMode(.screen)  // black becomes the tint, white stays white
            }
            .compositingGroup()
            .opacity(0.95)
        } else {
            cover
        }
    }

    // Shown when nothing plays: up to 4 playlists; a click plays one in random order.
    private var playlistGrid: some View {
        let gap = 8.0
        let columns = min(np.playlists.count, 2)  // a single playlist fills the widget
        let tile = (size - 20 - gap * Double(columns - 1)) / Double(columns)
        return LazyVGrid(columns: Array(repeating: GridItem(.fixed(tile), spacing: gap), count: columns), spacing: gap) {
            ForEach(np.playlists) { p in
                Button { np.shuffle(p.id) } label: {
                    ZStack(alignment: .bottomLeading) {
                        if let cover = p.cover {
                            art(cover)
                        } else {
                            Color.gray.opacity(0.3)
                            Image(systemName: "music.note.list").font(.system(size: 30 * k))
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                        }
                        if size >= 344 {
                            Text(p.name).font(.caption.bold()).lineLimit(1)
                                .foregroundStyle(.white).shadow(radius: 3).padding(8)
                        }
                    }
                    .frame(width: tile, height: tile)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Lecture aléatoire : \(p.name)")
            }
        }
    }

    @ViewBuilder private var settings: some View {
        Picker("Style", selection: $style) {
            Text("Liquid Glass").tag("glass")
            Text("Coloré").tag("color")
        }
        .pickerStyle(.inline)
        Picker("Taille", selection: $size) {
            Text("Petit").tag(164.0)
            Text("Grand").tag(344.0)
        }
        .pickerStyle(.inline)
        Menu("Playlists affichées") {
            if np.allPlaylists.isEmpty {
                Text("Ouvre Music pour charger tes playlists")
            }
            ForEach(np.allPlaylists, id: \.self) { p in
                Toggle(p[1], isOn: Binding(get: { np.chosen.contains(p[0]) }, set: { _ in np.toggle(p[0]) }))
            }
            if !np.chosen.isEmpty {
                Divider()
                Button("Afficher mes favoris") { np.chosen.forEach(np.toggle) }
            }
        }
        Divider()
        Toggle("Verrouiller la position", isOn: $locked)
        Button("Quitter") { NSApp.terminate(nil) }
    }

    private var controls: some View {
        ZStack {
            // No scrim or player buttons over the playlist grid: its covers must stay clickable.
            if !np.title.isEmpty {
                Color.black.opacity(glass ? 0.15 : 0.4)
                let buttons = HStack(spacing: 24 * k) {
                    button("backward.fill", "Précédent") { np.send("previous track") }
                    button(np.playing ? "pause.fill" : "play.fill", np.playing ? "Pause" : "Lecture") {
                        np.send("playpause")
                    }
                    .font(.system(size: 36 * k))
                    button("forward.fill", "Suivant") { np.send("next track") }
                }
                .font(.system(size: 22 * k))
                if glass {
                    buttons.padding(.horizontal, 18 * k).padding(.vertical, 10 * k)
                        .modifier(Backdrop(colored: false, cover: nil))
                } else {
                    buttons
                }
            }

            Menu {
                settings
            } label: {
                Image(systemName: "gearshape.fill")
            }
            .menuStyle(.borderlessButton)
            .menuIndicator(.hidden)
            .fixedSize()
            .accessibilityLabel("Paramètres")
            .padding(8)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
        }
        .foregroundStyle(.white)
        .environment(\.colorScheme, .dark)  // keeps the gear white on the dark scrim
    }

    private func button(_ icon: String, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: icon) }
            .buttonStyle(.plain)
            .accessibilityLabel(label)
    }
}

final class Panel: NSPanel {
    override var canBecomeKey: Bool { true }
}

let defaults = UserDefaults.standard
if let saved = defaults.object(forKey: "size") as? Double { defaults.set(saved < 300 ? 164.0 : 344.0, forKey: "size") }
let app = NSApplication.shared
app.setActivationPolicy(.accessory)
let np = NowPlaying()
let host = NSHostingView(rootView: WidgetView(np: np))
let panel = Panel(
    contentRect: NSRect(origin: .zero, size: host.fittingSize),
    styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
// Report the SwiftUI size (for fittingSize) without letting the hosting view resize the window itself.
if #available(macOS 13, *) { host.sizingOptions = [.intrinsicContentSize] }
panel.contentView = host
panel.isOpaque = false
panel.backgroundColor = .clear
// Just above the desktop icons and below every app window, like Apple's desktop widgets.
panel.level = NSWindow.Level(rawValue: Int(CGWindowLevelForKey(.desktopIconWindow)) + 1)
panel.collectionBehavior = [.canJoinAllSpaces, .stationary, .ignoresCycle]
panel.hidesOnDeactivate = false
if !panel.setFrameUsingName("MusicWidget") { panel.center() }
panel.setFrameAutosaveName("MusicWidget")
// The tint follows the wallpaper under the widget: redone when either changes.
var tintedFor = ""
func retint(_ frame: NSRect) {
    let screen = NSScreen.screens.first(where: { $0.frame.intersects(frame) })
    let key = "\(screen.flatMap { NSWorkspace.shared.desktopImageURL(for: $0)?.path } ?? "") \(frame)"
    guard key != tintedFor else { return }
    tintedFor = key
    if let tint = wallpaperTint(under: frame) { np.tint = tint }
}
// Called at launch, after a resize and after a move.
fitWindow = {
    let size = host.fittingSize
    var frame = panel.frame
    frame.origin.y += frame.height - size.height
    frame.size = size
    panel.setFrame(frame, display: true)
    retint(frame)
    clearDesktopIcons(from: frame)
}
fitWindow()
panel.orderFrontRegardless()
// New files land anywhere on the desktop, and the wallpaper can change: check every few seconds.
// shortcut: if Finder access is refused, this retries (and logs) every 5 s; add a back-off if that matters.
Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { _ in
    clearDesktopIcons(from: panel.frame)
    retint(panel.frame)  // the wallpaper may have changed
}
app.run()
