/*
 * Qualità delle immagini in base alla rete, come Pace.java dell'app Android: se un'immagine grande ci mette
 * troppo ad arrivare la qualità JPEG scende, se la rete va veloce risale. Le zone arrivate a qualità ridotta
 * si richiedono di nuovo, nitide, appena lo schermo si ferma. Tempi in secondi.
 */
struct Pace {
    static let levels = [7, 4, 1]   // qualità JPEG di VNC (0-9): 86, 62 e 29 su 100
    private let big = 50_000, slow = 0.045, quick = 0.015, still = 0.3

    private var idx = 0, skip = 1, stale = 0, fast = 0
    private var lastBig = 0.0
    private var zone: (x1: Int, y1: Int, x2: Int, y2: Int)?

    var quality: Int { Pace.levels[idx] }
    var pending: Bool { zone != nil }

    mutating func reset() { zone = nil; skip = 2 }

    mutating func rect(_ x: Int, _ y: Int, _ w: Int, _ h: Int) {
        if (idx == 0 && stale == 0) || w == 0 || h == 0 { return }
        let z = zone ?? (x, y, x + w, y + h)
        zone = (min(z.x1, x), min(z.y1, y), max(z.x2, x + w), max(z.y2, y + h))
    }

    /// Fine di un aggiornamento: byte ricevuti e secondi ad aspettarli. true = qualità cambiata.
    mutating func done(_ bytes: Int, _ wait: Double, _ now: Double) -> Bool {
        if stale > 0 { stale -= 1 }
        if bytes < big { return false }
        lastBig = now
        if skip > 0 { skip -= 1; return false }   // già in viaggio quando la qualità è cambiata
        if wait > slow {
            fast = 0
            if idx == Pace.levels.count - 1 { return false }
            idx += 1
            skip = 2
            return true
        }
        fast = wait < quick ? fast + 1 : 0
        if idx == 0 || fast < 20 { return false }
        idx -= 1
        fast = 0; skip = 2; stale = 2
        return true
    }

    /// Zona da richiedere a qualità piena (che torna quella corrente), o nil.
    mutating func refresh(_ now: Double) -> (x: Int, y: Int, w: Int, h: Int)? {
        guard let z = zone, (idx == 0 && stale == 0) || now - lastBig >= still else { return nil }
        idx = 0; stale = 0; fast = 0
        reset()
        return (z.x1, z.y1, z.x2 - z.x1, z.y2 - z.y1)
    }
}
