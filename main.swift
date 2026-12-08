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
    @Published var playlists = NowPlaying.cachedPlaylists()
    // Not @State: its macro plugin ships only with full Xcode, not the Command Line Tools.
    @Published var hover = false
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

    static func cachedPlaylists() -> [Playlist] {
        (UserDefaults.standard.array(forKey: "playlists") as? [[String]] ?? []).compactMap { p in
            guard p.count == 2, isMusicID(p[0]) else { return nil }
            return Playlist(id: p[0], name: p[1], cover: NSImage(contentsOf: coverDir.appendingPathComponent(p[0])))
        }
    }

    // Music does not expose its pinned items to scripts, so the widget shows the favorited playlists.
    private func loadPlaylists() {
        guard Date().timeIntervalSince(playlistsLoaded) > 60 else { return }
        playlistsLoaded = Date()
        let script = """
        tell application id "\(music)"
            set out to ""
            repeat with p in (user playlists whose favorited is true)
                set out to out & (persistent ID of p) & tab & (name of p) & linefeed
            end repeat
            return out
        end tell
        """
        guard let text = osa(script)?.stringValue else { return }
        let list = text.split(separator: "\n").map { $0.components(separatedBy: "\t") }
            .filter { $0.count == 2 && isMusicID($0[0]) }.prefix(4)
        for p in list {
            let art = "raw data of artwork 1 of track 1 of (first user playlist whose persistent ID is \"\(p[0])\")"
            if let data = osa("tell application id \"\(music)\" to get \(art)")?.data {
                try? data.write(to: coverDir.appendingPathComponent(p[0]))
            }
        }
        UserDefaults.standard.set(Array(list), forKey: "playlists")
        playlists = Self.cachedPlaylists()
    }
}

// A blur of whatever is behind the window (the wallpaper), so it takes the desktop's colors.
struct DesktopBlur: NSViewRepresentable {
    func makeNSView(context: Context) -> NSVisualEffectView {
        let view = NSVisualEffectView()
        view.material = .popover
        view.blendingMode = .behindWindow
        view.state = .active  // the widget's app is never frontmost
        return view
    }
    func updateNSView(_ view: NSVisualEffectView, context: Context) {}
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
                .background(DesktopBlur())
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
    // Apple's desktop widget sizes, in points: small 170 x 170, large 364 x 382.
    @AppStorage("size") private var size = 364.0
    @AppStorage("locked") private var locked = false
    private var height: Double { size >= 364 ? 382 : size }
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
        .frame(width: size, height: height)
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
            .onEnded { _ in dragStart = nil })
    }

    // Liquid Glass, like Apple's Photos widget in its clear look: a grayscale, see-through image
    // that the blurred wallpaper behind it tints. "Coloré" keeps the true colors.
    private func art(_ image: NSImage) -> some View {
        Image(nsImage: image).resizable().scaledToFill()
            .saturation(glass ? 0 : 1)
            .opacity(glass ? 0.6 : 1)
    }

    // Shown when nothing plays: up to 4 favorited playlists; a click plays one in random order.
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
                        if size >= 364 {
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
            Text("Petit").tag(170.0)
            Text("Grand").tag(364.0)
        }
        .pickerStyle(.inline)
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
if defaults.object(forKey: "size") != nil, defaults.double(forKey: "size") != 170 { defaults.set(364.0, forKey: "size") }
let app = NSApplication.shared
app.setActivationPolicy(.accessory)
let host = NSHostingView(rootView: WidgetView(np: NowPlaying()))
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
fitWindow = {
    let size = host.fittingSize
    var frame = panel.frame
    frame.origin.y += frame.height - size.height
    frame.size = size
    panel.setFrame(frame, display: true)
}
fitWindow()
panel.orderFrontRegardless()
app.run()
