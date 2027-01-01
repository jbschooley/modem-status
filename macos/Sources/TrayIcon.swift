import AppKit

enum IconStyle: String, CaseIterable {
    case barsTech = "bars_tech"
    case barsTechCompact = "bars_tech_compact"
    case barsRsrp = "bars_rsrp"
    case dotsTech = "dots_tech"
    case barsOnly = "bars_only"
    case rsrp = "rsrp"
    case band = "band"
    case techOnly = "tech_only"

    var label: String {
        switch self {
        case .barsTech: return "Bars + Tech (stacked)"
        case .barsTechCompact: return "Bars + Tech (wide bars)"
        case .barsRsrp: return "Bars + RSRP"
        case .dotsTech: return "Signal dots + Tech"
        case .barsOnly: return "Signal bars only"
        case .rsrp: return "RSRP number (-88)"
        case .band: return "Band (B66 / n77)"
        case .techOnly: return "Tech badge only (5G / LTE)"
        }
    }
}

/// Renders crisp monochrome template NSImages for the macOS menu bar (auto-tinted for Light/Dark mode).
enum TrayIcon {
    static func render(snapshot: ModemSnapshot, primary: IconStyle, secondary: IconStyle?) -> NSImage {
        let singleW: CGFloat = 20
        let h: CGFloat = 18
        let gap: CGFloat = 4
        let showSecond = secondary != nil && snapshot.connected && snapshot.error == nil
        let totalW = showSecond ? (singleW * 2 + gap) : singleW

        let img = NSImage(size: NSSize(width: totalW, height: h), flipped: true) { _ in
            drawStyle(snapshot: snapshot, style: primary, originX: 0, width: singleW, height: h)
            if let sec = secondary, showSecond {
                drawStyle(snapshot: snapshot, style: sec, originX: singleW + gap, width: singleW, height: h)
            }
            return true
        }
        img.isTemplate = true
        return img
    }

    private static func drawStyle(snapshot: ModemSnapshot, style: IconStyle, originX: CGFloat, width: CGFloat, height: CGFloat) {
        if snapshot.error != nil || !snapshot.connected {
            drawBars(bars: 0, maxBars: 5, rect: NSRect(x: originX + 2, y: 5, width: width - 4, height: height - 6))
            let xPath = NSBezierPath()
            xPath.lineWidth = 1.5
            xPath.lineCapStyle = .round
            xPath.move(to: NSPoint(x: originX + 2, y: 2))
            xPath.line(to: NSPoint(x: originX + 7, y: 7))
            xPath.move(to: NSPoint(x: originX + 7, y: 2))
            xPath.line(to: NSPoint(x: originX + 2, y: 7))
            NSColor.black.setStroke()
            xPath.stroke()
            return
        }

        switch style {
        case .rsrp:
            let t = snapshot.rsrp.map { "\($0)" } ?? "--"
            drawCenteredText(t, rect: NSRect(x: originX, y: 0, width: width, height: height))
        case .band:
            let t = (snapshot.primaryBand?.isEmpty == false) ? snapshot.primaryBand! : snapshot.tech
            drawCenteredText(t.isEmpty ? "--" : t, rect: NSRect(x: originX, y: 0, width: width, height: height))
        case .techOnly:
            drawCenteredText(snapshot.tech.isEmpty ? "OK" : snapshot.tech, rect: NSRect(x: originX, y: 0, width: width, height: height))
        case .barsOnly:
            drawBars(bars: snapshot.bars, maxBars: snapshot.maxBars, rect: NSRect(x: originX + 1, y: 2, width: width - 2, height: height - 4))
        case .barsTechCompact:
            drawBars(bars: snapshot.bars, maxBars: snapshot.maxBars, rect: NSRect(x: originX + 1, y: 3, width: width - 2, height: height - 4))
            if !snapshot.tech.isEmpty {
                drawSmallTopText(snapshot.tech, originX: originX, width: width, centered: false)
            }
        case .barsRsrp:
            let t = snapshot.rsrp.map { "\($0)" } ?? "--"
            drawSmallTopText(t, originX: originX, width: width, centered: true)
            drawBars(bars: snapshot.bars, maxBars: snapshot.maxBars, rect: NSRect(x: originX + 2, y: 8, width: width - 4, height: height - 9))
        case .dotsTech:
            if !snapshot.tech.isEmpty {
                drawSmallTopText(snapshot.tech, originX: originX, width: width, centered: true)
            }
            drawDots(bars: snapshot.bars, maxBars: snapshot.maxBars, originX: originX + 1, width: width - 2, cy: 13)
        case .barsTech:
            if !snapshot.tech.isEmpty {
                drawSmallTopText(snapshot.tech, originX: originX, width: width, centered: false)
            }
            drawBars(bars: snapshot.bars, maxBars: snapshot.maxBars, rect: NSRect(x: originX + 2, y: 7, width: width - 4, height: height - 8))
        }
    }

    private static func drawBars(bars: Int, maxBars: Int, rect: NSRect) {
        let count = max(3, min(5, maxBars))
        let gap: CGFloat = 1.2
        let w = (rect.width - gap * CGFloat(count - 1)) / CGFloat(count)
        for i in 0..<count {
            let x = rect.minX + CGFloat(i) * (w + gap)
            let frac = 0.24 + (0.76 * CGFloat(i) / CGFloat(max(1, count - 1)))
            let h = rect.height * frac
            let r = NSRect(x: x, y: rect.maxY - h, width: w, height: h)
            let color = i < bars ? NSColor.black : NSColor.black.withAlphaComponent(0.30)
            color.setFill()
            NSBezierPath(roundedRect: r, xRadius: 0.7, yRadius: 0.7).fill()
        }
    }

    private static func drawDots(bars: Int, maxBars: Int, originX: CGFloat, width: CGFloat, cy: CGFloat) {
        let count = max(3, min(5, maxBars))
        let d: CGFloat = 2.6
        let step = (width - d) / CGFloat(max(1, count - 1))
        for i in 0..<count {
            let x = originX + CGFloat(i) * step
            let r = NSRect(x: x, y: cy - d / 2, width: d, height: d)
            (i < bars ? NSColor.black : NSColor.black.withAlphaComponent(0.30)).setFill()
            NSBezierPath(ovalIn: r).fill()
        }
    }

    private static func drawSmallTopText(_ text: String, originX: CGFloat, width: CGFloat, centered: Bool) {
        let t = String(text.prefix(4))
        let font = NSFont.systemFont(ofSize: t.count >= 4 ? 6.0 : 7.0, weight: .bold)
        let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: NSColor.black]
        let sz = t.size(withAttributes: attrs)
        let x = centered ? (originX + (width - sz.width) / 2) : originX
        t.draw(at: NSPoint(x: x, y: 0), withAttributes: attrs)
    }

    private static func drawCenteredText(_ text: String, rect: NSRect) {
        let t = String(text.prefix(4))
        let font = NSFont.systemFont(ofSize: t.count <= 2 ? 10.5 : (t.count == 3 ? 8.5 : 7.0), weight: .bold)
        let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: NSColor.black]
        let sz = t.size(withAttributes: attrs)
        let p = NSPoint(x: rect.minX + (rect.width - sz.width) / 2, y: rect.minY + (rect.height - sz.height) / 2)
        t.draw(at: p, withAttributes: attrs)
    }
}
