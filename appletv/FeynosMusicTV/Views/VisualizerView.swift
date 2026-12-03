import SwiftUI

enum VisStyle {
    static let all = ["off", "bars", "wave", "circle", "mirror", "orb", "galaxy", "tunnel", "aurora", "ridges"]
    static func label(_ s: String) -> String {
        switch s {
        case "bars": return "Bars"
        case "wave": return "Wave"
        case "circle": return "Circle"
        case "mirror": return "Mirror"
        case "orb": return "Orb"
        case "galaxy": return "Galaxy"
        case "tunnel": return "Tunnel"
        case "aurora": return "Aurora"
        case "ridges": return "Ridges"
        default: return "Off"
        }
    }
    static func next(_ s: String) -> String { all[((all.firstIndex(of: s) ?? 0) + 1) % all.count] }
}

/// Smooths the bars so they rise fast and fall slowly, and decides where the sound comes from.
final class VisSmoother {
    var shown = [Float](repeating: 0, count: AudioTap.bandCount)
    private var lastTap = Date.distantPast
    private var playingSince: Date?

    // Shared motion state, same maths as the phone and desktop apps.
    var t: CGFloat = 0
    var dt: CGFloat = 1 / 60
    private var lastDate: Date?
    var bass: CGFloat = 0
    private var bassAvg: CGFloat = 0
    private var lastBeat: CGFloat = -1
    var beat = false
    var pulse: CGFloat = 0
    var rot: CGFloat = 0
    var level: CGFloat = 0

    struct Star { var a: CGFloat; var d: CGFloat; let s: CGFloat; let hue: CGFloat }
    struct Ring { var age: CGFloat; let shape: [Float]; let spin: CGFloat; let hue: CGFloat }
    var stars: [Star] = []
    var rings: [Ring] = []
    var lastRing: CGFloat = 0
    var history: [[Float]] = []
    var lastHist: CGFloat = 0

    func step(_ target: [Float], at date: Date = Date()) -> [Float] {
        dt = lastDate.map { min(0.1, max(0, CGFloat(date.timeIntervalSince($0)))) } ?? 1 / 60
        lastDate = date
        t += dt
        for i in shown.indices {
            let t = i < target.count ? target[i] : 0
            shown[i] = t > shown[i] ? shown[i] + (t - shown[i]) * 0.6 : shown[i] - (shown[i] - t) * 0.12
        }
        let nb = max(1, shown.count / 8)
        bass = CGFloat((0..<nb).reduce(Float(0)) { $0 + ($1 < target.count ? target[$1] : 0) }) / CGFloat(nb)
        bassAvg = bassAvg * 0.95 + bass * 0.05
        level = CGFloat(shown.reduce(0, +) / Float(max(shown.count, 1)))
        beat = bass > bassAvg * 1.3 && bass > 0.25 && t - lastBeat > 0.28
        if beat {
            lastBeat = t
            pulse = 1
        }
        pulse *= exp(-dt * 4)
        rot += dt * (0.15 + level * 0.8)
        return shown
    }

    /// Band value with the bass in the middle and the treble at both ends (p from 0 to 1).
    func mirrored(_ p: CGFloat, _ row: [Float]? = nil) -> CGFloat {
        let r = row ?? shown
        let d = abs(p - 0.5) * 2
        return CGFloat(r[min(r.count - 1, Int(d * CGFloat(r.count - 1)))])
    }

    /// Live sound when the audio tap is working; otherwise the song's analysed levels.
    @MainActor func source() -> (bands: [Float], wave: [Float]) {
        let player = Player.shared
        let tap = AudioTap.shared.frame()
        let now = Date()
        if tap.fresh { lastTap = now }
        if player.isPlaying { playingSince = playingSince ?? now } else { playingSince = nil }
        if tap.fresh || now.timeIntervalSince(lastTap) < 1.5 { return (tap.bands, tap.wave) }
        guard let song = player.current else { return (tap.bands, tap.wave) }
        // The tap has been quiet for a while during playback: use the backup.
        if let since = playingSince, now.timeIntervalSince(since) > 1.2 { AudioAnalysis.shared.need(song.id) }
        if player.isPlaying, let f = AudioAnalysis.shared.frame(song.id, at: player.exactTime) { return f }
        return (tap.bands, tap.wave)
    }
}

/// Album art, or the visualizer in its place when one is switched on.
struct ArtOrVisualizer: View {
    let song: Song
    var corner: CGFloat = 16
    @EnvironmentObject var settings: AppSettings

    var body: some View {
        if settings.visualizer == "off" {
            CoverImage(coverArt: song.coverArt, albumId: song.albumId, size: 1000, corner: corner)
        } else {
            ZStack {
                Color.black.opacity(0.3)
                if settings.visualizer == "circle" {
                    CoverImage(coverArt: song.coverArt, albumId: song.albumId, size: 600, corner: 1000)
                        .scaleEffect(0.42)
                }
                VisualizerView(style: settings.visualizer)
            }
            .aspectRatio(1, contentMode: .fit)
            .clipShape(RoundedRectangle(cornerRadius: corner))
        }
    }
}

struct VisualizerView: View {
    let style: String
    @State private var smoother = VisSmoother()

    var body: some View {
        TimelineView(.animation) { timeline in
            Canvas { gc, size in
                _ = timeline.date // redraw on every tick
                let frame = smoother.source()
                let bands = smoother.step(frame.bands, at: timeline.date)
                let accent = Color.accentColor
                let hue = VisDraw.hue(of: accent)
                switch style {
                case "mirror": VisDraw.mirror(&gc, size, smoother, hue)
                case "orb": VisDraw.orb(&gc, size, smoother, hue)
                case "galaxy": VisDraw.galaxy(&gc, size, smoother, hue)
                case "tunnel": VisDraw.tunnel(&gc, size, smoother, hue)
                case "aurora": VisDraw.aurora(&gc, size, smoother, hue)
                case "ridges": VisDraw.ridges(&gc, size, smoother, accent)
                case "bars":
                    let n = CGFloat(bands.count)
                    let gap = size.width / n * 0.25
                    let w = size.width / n - gap
                    for (i, v) in bands.enumerated() {
                        let h = max(4, CGFloat(v) * size.height * 0.9)
                        let rect = CGRect(x: CGFloat(i) * (w + gap) + gap / 2, y: size.height - h, width: w, height: h)
                        gc.fill(Path(roundedRect: rect, cornerRadius: w / 2),
                                with: .linearGradient(Gradient(colors: [.white, accent]), startPoint: CGPoint(x: 0, y: 0), endPoint: CGPoint(x: 0, y: size.height)))
                    }
                case "wave":
                    let level = CGFloat(bands.reduce(0, +) / Float(max(bands.count, 1)))
                    var path = Path()
                    for (i, v) in frame.wave.enumerated() {
                        let x = size.width * CGFloat(i) / CGFloat(max(frame.wave.count - 1, 1))
                        let y = size.height / 2 - CGFloat(v) * size.height * 0.45 * (0.6 + level)
                        if i == 0 { path.move(to: CGPoint(x: x, y: y)) } else { path.addLine(to: CGPoint(x: x, y: y)) }
                    }
                    gc.stroke(path, with: .color(accent.opacity(0.35)), lineWidth: 16)
                    gc.stroke(path, with: .color(accent), lineWidth: 6)
                default:
                    let c = CGPoint(x: size.width / 2, y: size.height / 2)
                    let m = min(size.width, size.height)
                    let r0 = m * 0.23, maxLen = m * 0.25
                    let n = bands.count * 2
                    for i in 0..<n {
                        let v = CGFloat(bands[i < bands.count ? i : n - 1 - i])
                        let a = 2 * CGFloat.pi * CGFloat(i) / CGFloat(n) - CGFloat.pi / 2
                        let len = 5 + v * maxLen
                        var p = Path()
                        p.move(to: CGPoint(x: c.x + cos(a) * r0, y: c.y + sin(a) * r0))
                        p.addLine(to: CGPoint(x: c.x + cos(a) * (r0 + len), y: c.y + sin(a) * (r0 + len)))
                        gc.stroke(p, with: .color(accent), style: StrokeStyle(lineWidth: 8, lineCap: .round))
                    }
                }
            }
        }
    }
}

/// The newer visualizer styles. Same shapes and maths as the phone and desktop apps.
enum VisDraw {
    static func hue(of color: Color) -> CGFloat {
        var h: CGFloat = 0, sat: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(color).getHue(&h, saturation: &sat, brightness: &b, alpha: &a)
        return sat < 0.05 ? 270 : h * 360
    }

    /// A colour from hue (degrees), saturation and lightness, like CSS hsl().
    static func hsl(_ h: CGFloat, _ s: CGFloat, _ l: CGFloat, _ a: CGFloat = 1) -> Color {
        let l = min(1, max(0, l)), s = min(1, max(0, s))
        let v = l + s * min(l, 1 - l)
        let sv = v == 0 ? 0 : 2 * (1 - l / v)
        let hh = (h.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360) / 360
        return Color(hue: hh, saturation: sv, brightness: v).opacity(min(1, max(0, a)))
    }

    /// Bars growing up and down from the middle, bass in the centre, in a sweep of colour.
    static func mirror(_ gc: inout GraphicsContext, _ size: CGSize, _ s: VisSmoother, _ hue: CGFloat) {
        let n = s.shown.count * 2
        let bw = size.width / CGFloat(n), mid = size.height / 2
        for i in 0..<n {
            let p = (CGFloat(i) + 0.5) / CGFloat(n)
            let v = s.mirrored(p), d = abs(p - 0.5) * 2
            let bh = max(3, v * size.height * 0.45)
            let col = hsl(hue + d * 140, 0.85, 0.6 + s.pulse * 0.15)
            gc.fill(Path(roundedRect: CGRect(x: CGFloat(i) * bw - bw * 0.1, y: mid - bh - 5, width: bw * 1.2, height: bh * 2 + 10), cornerRadius: bw * 0.6), with: .color(col.opacity(0.25)))
            gc.fill(Path(roundedRect: CGRect(x: CGFloat(i) * bw + bw * 0.15, y: mid - bh, width: bw * 0.7, height: bh * 2), cornerRadius: bw * 0.35), with: .color(col))
        }
    }

    /// Three soft shapes breathing with the music and turning against each other.
    static func orb(_ gc: inout GraphicsContext, _ size: CGSize, _ s: VisSmoother, _ hue: CGFloat) {
        let c = CGPoint(x: size.width / 2, y: size.height / 2)
        let m = min(size.width, size.height)
        let r0 = m * 0.24 * (1 + s.pulse * 0.08)
        let n = s.shown.count * 2
        for k in stride(from: 2, through: 0, by: -1) {
            let kk = CGFloat(k)
            let dir: CGFloat = k % 2 == 1 ? -1 : 1
            let pts: [CGPoint] = (0..<n).map { i in
                let v = s.mirrored(CGFloat(i) / CGFloat(n))
                let a = 2 * .pi * CGFloat(i) / CGFloat(n) + s.rot * dir * (1 + kk * 0.5)
                let r = r0 * (1 - kk * 0.12) + v * m * 0.2 * (1 - kk * 0.25)
                return CGPoint(x: c.x + cos(a) * r, y: c.y + sin(a) * r)
            }
            var path = Path()
            for i in 0...n {
                let p = pts[i % n], q = pts[(i + 1) % n]
                let mp = CGPoint(x: (p.x + q.x) / 2, y: (p.y + q.y) / 2)
                if i == 0 { path.move(to: mp) } else { path.addQuadCurve(to: mp, control: p) }
            }
            path.closeSubpath()
            let hk = hue + kk * 45
            var layer = gc
            layer.blendMode = .plusLighter
            layer.fill(path, with: .radialGradient(Gradient(colors: [hsl(hk, 0.9, 0.65, 0.28), hsl(hk, 0.9, 0.45, 0.04)]), center: c, startRadius: 0, endRadius: r0 * 1.6))
            layer.stroke(path, with: .color(hsl(hk, 0.95, 0.6, 0.3)), lineWidth: (3 - kk) * 7)
            gc.stroke(path, with: .color(hsl(hk, 0.95, 0.78, 0.9)), lineWidth: (3 - kk) * 3)
        }
    }

    /// Stars streaming out of the centre, faster on loud parts and bursting on the beat.
    static func galaxy(_ gc: inout GraphicsContext, _ size: CGSize, _ s: VisSmoother, _ hue: CGFloat) {
        let c = CGPoint(x: size.width / 2, y: size.height / 2)
        let m = max(size.width, size.height)
        let spawn = Int((2 + s.level * 10 + (s.beat ? 40 : 0)) * s.dt * 60 + 0.5)
        for _ in 0..<spawn where s.stars.count < 500 {
            s.stars.append(.init(a: .random(in: 0..<(2 * .pi)), d: .random(in: 0..<0.02), s: .random(in: 0.12..<0.42), hue: .random(in: 0..<70)))
        }
        let speed = 0.5 + s.level * 3 + s.pulse * 3
        let gr = m * 0.18 * (1 + s.bass)
        gc.fill(Path(ellipseIn: CGRect(x: c.x - gr, y: c.y - gr, width: gr * 2, height: gr * 2)),
                with: .radialGradient(Gradient(colors: [hsl(hue, 0.9, 0.7, 0.35 + s.pulse * 0.3), hsl(hue, 0.9, 0.5, 0)]), center: c, startRadius: 0, endRadius: gr))
        var layer = gc
        layer.blendMode = .plusLighter
        var kept: [VisSmoother.Star] = []
        kept.reserveCapacity(s.stars.count)
        for var p in s.stars {
            p.d += p.s * s.dt * speed * (0.3 + p.d * 2)
            p.a += s.dt * 0.35 * (1 - min(1, p.d))
            if p.d > 0.8 { continue }
            let r = (0.0015 + p.d * 0.006) * m * (1 + s.pulse * 0.6)
            let x = c.x + cos(p.a) * p.d * m, y = c.y + sin(p.a) * p.d * m
            layer.fill(Path(ellipseIn: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)), with: .color(hsl(hue + p.hue, 0.9, 0.7 + p.d * 0.3, min(1, p.d * 5))))
            kept.append(p)
        }
        s.stars = kept
    }

    /// Rings rushing towards you, each shaped by the sound at the moment it was sent.
    static func tunnel(_ gc: inout GraphicsContext, _ size: CGSize, _ s: VisSmoother, _ hue: CGFloat) {
        let c = CGPoint(x: size.width / 2, y: size.height / 2)
        let m = hypot(size.width, size.height) / 2
        if s.beat || s.t - s.lastRing > 0.15 {
            s.lastRing = s.t
            s.rings.append(.init(age: 0, shape: s.shown, spin: s.rot, hue: s.beat ? 40 : 0))
        }
        let n = s.shown.count * 2
        var kept: [VisSmoother.Ring] = []
        for var r in s.rings {
            r.age += s.dt * (1 + s.level * 1.5)
            let big = m * 0.03 * exp(r.age * 2.2)
            if big > m * 1.1 { continue }
            let f = big / m
            var path = Path()
            for i in 0...n {
                let j = i % n
                let v = s.mirrored(CGFloat(j) / CGFloat(n), r.shape)
                let a = 2 * .pi * CGFloat(j) / CGFloat(n) + r.spin
                let rr = big * (1 + v * 0.35)
                let pt = CGPoint(x: c.x + cos(a) * rr, y: c.y + sin(a) * rr)
                if i == 0 { path.move(to: pt) } else { path.addLine(to: pt) }
            }
            gc.stroke(path, with: .color(hsl(hue + r.hue + f * 80, 0.9, 0.65, min(1, f * 4) * (1.1 - f))), style: StrokeStyle(lineWidth: 2 + f * 22, lineJoin: .round))
            kept.append(r)
        }
        s.rings = kept
    }

    /// Layers of coloured light drifting like the northern lights, lifted by bass, mids and treble.
    static func aurora(_ gc: inout GraphicsContext, _ size: CGSize, _ s: VisSmoother, _ hue: CGFloat) {
        let w = size.width, h = size.height
        let layers = 4, per = s.shown.count / layers, steps = 96
        var layer = gc
        layer.blendMode = .plusLighter
        for k in 0..<layers {
            let kk = CGFloat(k)
            let lv = CGFloat((0..<per).reduce(Float(0)) { $0 + s.shown[k * per + $1] }) / CGFloat(per)
            let amp = h * (0.04 + lv * 0.2 + s.pulse * 0.03)
            let base = h * (0.38 + kk * 0.1)
            var line = Path()
            for st in 0...steps {
                let x = CGFloat(st) / CGFloat(steps)
                let y = base + sin(x * .pi * 2 * (1 + kk * 0.5) + s.t * (0.6 + kk * 0.3)) * amp
                    + sin(x * .pi * 2 * 3.1 + s.t * 1.3 + kk) * amp * 0.4
                if st == 0 { line.move(to: CGPoint(x: 0, y: y)) } else { line.addLine(to: CGPoint(x: w * x, y: y)) }
            }
            var fill = line
            fill.addLine(to: CGPoint(x: w, y: h))
            fill.addLine(to: CGPoint(x: 0, y: h))
            fill.closeSubpath()
            let hk = hue + kk * 35
            layer.fill(fill, with: .linearGradient(Gradient(colors: [hsl(hk, 0.9, 0.65, 0.4), hsl(hk, 0.9, 0.4, 0)]), startPoint: CGPoint(x: 0, y: base - amp), endPoint: CGPoint(x: 0, y: base + h * 0.4)))
            gc.stroke(line, with: .color(hsl(hk, 1, 0.8, 0.85)), lineWidth: 4)
        }
    }

    /// Rows of past sound lined up like mountain ridges, newest at the front.
    static func ridges(_ gc: inout GraphicsContext, _ size: CGSize, _ s: VisSmoother, _ accent: Color) {
        let w = size.width, h = size.height
        if s.t - s.lastHist > 0.06 || s.history.isEmpty {
            s.lastHist = s.t
            s.history.append(s.shown)
            if s.history.count > 28 { s.history.removeFirst() }
        }
        let rows = 28, pts = 80
        for (j, row) in s.history.enumerated() {
            let depth = CGFloat(j + rows - s.history.count) / CGFloat(rows - 1)
            let base = h * (0.14 + depth * 0.8), sx = 0.5 + depth * 0.5
            let x0 = w * (1 - sx) / 2, span = w * sx
            var path = Path()
            path.move(to: CGPoint(x: x0, y: base))
            for p in 0...pts {
                let q = CGFloat(p) / CGFloat(pts)
                let env = pow(sin(q * .pi), 1.5)
                path.addLine(to: CGPoint(x: x0 + span * q, y: base - s.mirrored(q, row) * h * 0.3 * sx * env))
            }
            path.addLine(to: CGPoint(x: x0 + span, y: base))
            gc.fill(path, with: .color(Color(red: 0.03, green: 0.03, blue: 0.05)))
            gc.stroke(path, with: .color((depth > 0.9 ? Color.white : accent).opacity(0.25 + depth * 0.75)), style: StrokeStyle(lineWidth: 3, lineJoin: .round))
        }
    }
}

/// The visualizer filling the whole screen. Select changes the style, left and right skip,
/// play/pause works as usual and Menu closes it.
struct FullScreenVisualizer: View {
    @EnvironmentObject var player: Player
    @EnvironmentObject var settings: AppSettings
    @Environment(\.dismiss) private var dismiss
    @State private var showInfo = true
    @State private var hideTask: Task<Void, Never>?

    var body: some View {
        let style = settings.visualizer == "off" ? "bars" : settings.visualizer
        ZStack {
            Color.black
                .overlay {
                    if let song = player.current {
                        CoverImage(coverArt: song.coverArt, albumId: song.albumId, size: 600, corner: 0)
                            .frame(width: 2100, height: 2100)
                            .blur(radius: 80)
                            .opacity(0.35)
                    }
                }
                .clipped()
                .ignoresSafeArea()
            if let song = player.current {
                if style == "circle" {
                    CoverImage(coverArt: song.coverArt, albumId: song.albumId, size: 800, corner: 1000)
                        .frame(width: 400, height: 400)
                }
            }
            Group {
                if style == "circle" {
                    VisualizerView(style: style).frame(width: 900, height: 900)
                } else if style == "bars" || style == "wave" {
                    VisualizerView(style: style).padding(.horizontal, 80).padding(.vertical, 120)
                } else {
                    VisualizerView(style: style).ignoresSafeArea()
                }
            }
            if showInfo, let song = player.current {
                VStack(alignment: .leading, spacing: 6) {
                    Spacer()
                    Text(song.name).font(.title2).bold().lineLimit(1)
                    Text(song.artistName).font(.headline).foregroundStyle(.secondary).lineLimit(1)
                    Text("Select: change style  ·  ◀ ▶ skip  ·  Menu: close")
                        .font(.caption).foregroundStyle(.secondary).padding(.top, 8)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(60)
                .transition(.opacity)
            }
        }
        .focusable()
        .onTapGesture {
            let next = VisStyle.next(style) == "off" ? "bars" : VisStyle.next(style)
            settings.visualizer = next
            toast("Visualizer: \(VisStyle.label(next))")
            poke()
        }
        .onPlayPauseCommand { player.toggle(); poke() }
        .onMoveCommand { dir in
            switch dir {
            case .left: player.previous()
            case .right: player.next()
            default: break
            }
            poke()
        }
        .onExitCommand { dismiss() }
        .onAppear {
            if settings.visualizer == "off" { settings.visualizer = "bars" }
            poke()
        }
        .onDisappear { hideTask?.cancel() }
    }

    /// Shows the song details for a few seconds.
    private func poke() {
        withAnimation { showInfo = true }
        hideTask?.cancel()
        hideTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 5_000_000_000)
            if !Task.isCancelled { withAnimation(.easeOut(duration: 1)) { showInfo = false } }
        }
    }
}
