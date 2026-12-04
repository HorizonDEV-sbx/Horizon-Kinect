/*
 * Horizon Kinect (iPhone/iPad): lo schermo virtuale del PC a tutto schermo, comandato con il touch,
 * come ViewerActivity.java. Tocca = clic sinistro, tieni premuto = clic destro, trascina = trascinamento,
 * due dita su e giù = rotella, pizzica = zoom, ⌨ = tastiera. Su iPad anche mouse/trackpad e tastiera fisica.
 */
import SwiftUI
import UIKit

struct ViewerScreen: UIViewControllerRepresentable {
    let connection: Connection
    /// nil = chiuso dall'utente, altrimenti il messaggio d'errore da mostrare.
    let onClose: (String?) -> Void

    func makeUIViewController(context: Context) -> ViewerController {
        ViewerController(connection: connection, onClose: onClose)
    }

    func updateUIViewController(_ vc: ViewerController, context: Context) {}
}

final class ViewerController: UIViewController {
    private let connection: Connection
    private let onClose: (String?) -> Void
    private let rfb = Rfb()
    private var fbView: FbView!
    private let status = UILabel()
    private var finished = false

    init(connection: Connection, onClose: @escaping (String?) -> Void) {
        self.connection = connection
        self.onClose = onClose
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }
    override var preferredScreenEdgesDeferringSystemGestures: UIRectEdge { .all }
    override var canBecomeFirstResponder: Bool { true }   // tastiera fisica anche senza la tastiera a schermo

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        fbView = FbView(rfb: rfb)
        fbView.frame = view.bounds
        fbView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(fbView)

        status.text = "Collegamento a \(connection.host)…"
        status.textColor = UIColor(Hz.text)
        status.font = .systemFont(ofSize: 20)
        status.textAlignment = .center
        status.numberOfLines = 0
        status.frame = view.bounds
        status.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(status)

        // pillola di comandi in stile Horizon (tastiera, scollega)
        let pill = UIStackView()
        pill.axis = .horizontal
        pill.backgroundColor = UIColor(red: 0x4A / 255, green: 0x1F / 255, blue: 0x5C / 255, alpha: 0x9E / 255)
        pill.layer.cornerRadius = 26
        pill.alpha = 0.85
        pill.isLayoutMarginsRelativeArrangement = true
        pill.directionalLayoutMargins = NSDirectionalEdgeInsets(top: 2, leading: 6, bottom: 2, trailing: 6)
        pill.addArrangedSubview(pillButton("⌨", label: "Tastiera") { [weak self] in self?.fbView.toggleKeyboard() })
        pill.addArrangedSubview(pillButton("✕", label: "Scollega") { [weak self] in self?.close(nil) })
        pill.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(pill)
        NSLayoutConstraint.activate([
            pill.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -16),
            pill.bottomAnchor.constraint(equalTo: view.keyboardLayoutGuide.topAnchor, constant: -16),
        ])
        view.keyboardLayoutGuide.followsUndockedKeyboard = true

        rfb.onResize = { [weak self] w, h in DispatchQueue.main.async { self?.fbView.resized(w, h) } }
        rfb.onUpdate = { [weak self] x, y, w, h in self?.fbView.markDirty(x, y, w, h) }
        let c = connection, rfb = rfb
        Thread.detachNewThread { [weak self] in
            do {
                try rfb.connect(host: c.host, port: c.port, password: c.code)
                DispatchQueue.main.async { self?.status.isHidden = true; self?.fbView.resized(rfb.width, rfb.height) }
                try rfb.loop()
            } catch RfbError.auth {
                DispatchQueue.main.async { self?.close("Codice errato: controlla il codice mostrato sul PC") }
            } catch {
                let m = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
                DispatchQueue.main.async { self?.close("Collegamento interrotto: \(m)") }
            }
        }
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        UIApplication.shared.isIdleTimerDisabled = true
        becomeFirstResponder()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        UIApplication.shared.isIdleTimerDisabled = false
    }

    private func close(_ message: String?) {
        guard !finished else { return }
        finished = true
        fbView.stop()
        rfb.close()
        onClose(message)
    }

    private func pillButton(_ title: String, label: String, _ action: @escaping () -> Void) -> UIButton {
        let b = UIButton(type: .system, primaryAction: UIAction { _ in action() })
        b.setTitle(title, for: .normal)
        b.setTitleColor(UIColor(Hz.text), for: .normal)
        b.titleLabel?.font = .systemFont(ofSize: 24)
        b.accessibilityLabel = label
        b.widthAnchor.constraint(equalToConstant: 52).isActive = true
        b.heightAnchor.constraint(equalToConstant: 48).isActive = true
        return b
    }

    // MARK: - tastiera fisica (iPad, Mac con iPhone/iPad nel simulatore)

    override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        if !fbView.handlePresses(presses, down: true) { super.pressesBegan(presses, with: event) }
    }

    override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        if !fbView.handlePresses(presses, down: false) { super.pressesEnded(presses, with: event) }
    }

    override func pressesCancelled(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        if !fbView.handlePresses(presses, down: false) { super.pressesCancelled(presses, with: event) }
    }
}

// MARK: - vista dello schermo

final class FbView: UIView, UIKeyInput {
    private let rfb: Rfb
    private var fbW = 0, fbH = 0
    private var dirty = false
    private let dirtyLock = NSLock()
    private var link: CADisplayLink?
    private let imageLayer = CALayer()

    private var scale: CGFloat = 1, ox: CGFloat = 0, oy: CGFloat = 0, fit: CGFloat = 1
    private var zoom: CGFloat = 1   // zoom a due dita (utile sui telefoni): 1 = schermo intero

    // gesti
    private var touches: [UITouch] = []
    private var down = CGPoint.zero, lastY: CGFloat = 0
    private var dragging = false, longDone = false, multi = false
    private var scrollAcc: CGFloat = 0
    private var twoFinger = 0   // 0 da decidere, 1 zoom/spostamento, 2 rotella
    private var startDist: CGFloat = 0, startZoom: CGFloat = 1, startCy: CGFloat = 0, gfx: CGFloat = 0, gfy: CGFloat = 0
    private var longPress: DispatchWorkItem?
    private var pointerButtons = 0   // mouse o trackpad (iPad)
    private var keysDown: [UIKeyboardHIDUsage: UInt32] = [:]

    init(rfb: Rfb) {
        self.rfb = rfb
        super.init(frame: .zero)
        backgroundColor = .black
        isMultipleTouchEnabled = true
        imageLayer.magnificationFilter = .linear
        imageLayer.minificationFilter = .trilinear
        layer.addSublayer(imageLayer)
        link = CADisplayLink(target: WeakTarget(self), selector: #selector(WeakTarget.tick))
        link?.add(to: .main, forMode: .common)

        // mouse e trackpad su iPad: il puntatore segue il mouse anche senza clic, rotella e due dita scorrono
        addGestureRecognizer(UIHoverGestureRecognizer(target: self, action: #selector(hover(_:))))
        let scroll = UIPanGestureRecognizer(target: self, action: #selector(wheel(_:)))
        scroll.allowedScrollTypesMask = .all
        scroll.allowedTouchTypes = []
        addGestureRecognizer(scroll)
    }

    required init?(coder: NSCoder) { fatalError() }

    func stop() {
        link?.invalidate()
        link = nil
        longPress?.cancel()
        if isFirstResponder { resignFirstResponder() }
    }

    func resized(_ w: Int, _ h: Int) {
        fbW = w; fbH = h
        markDirty(0, 0, w, h)
        setNeedsLayout()
    }

    func markDirty(_ x: Int, _ y: Int, _ w: Int, _ h: Int) {
        dirtyLock.lock(); dirty = true; dirtyLock.unlock()
    }

    fileprivate func renderFrame() {
        dirtyLock.lock()
        let d = dirty
        dirty = false
        dirtyLock.unlock()
        guard d, fbW > 0 else { return }
        rfb.lock.lock()
        let w = rfb.width, h = rfb.height
        guard let fb = rfb.fb, w > 0 else { rfb.lock.unlock(); return }
        let data = Data(bytes: fb, count: w * h * 4)   // copia: il thread di rete continua a disegnare
        rfb.lock.unlock()
        guard let provider = CGDataProvider(data: data as CFData),
              let img = CGImage(width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: w * 4,
                                space: CGColorSpaceCreateDeviceRGB(),
                                bitmapInfo: CGBitmapInfo(rawValue: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.noneSkipFirst.rawValue),
                                provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent) else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        imageLayer.contents = img
        CATransaction.commit()
        if w != fbW || h != fbH { fbW = w; fbH = h; setNeedsLayout() }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        place()
    }

    /// Centrato se più piccolo della vista, altrimenti senza bordi vuoti.
    private func place() {
        guard fbW > 0, fbH > 0, bounds.width > 0 else { return }
        fit = min(bounds.width / CGFloat(fbW), bounds.height / CGFloat(fbH))
        scale = fit * zoom
        let bw = CGFloat(fbW) * scale, bh = CGFloat(fbH) * scale
        ox = bw <= bounds.width ? (bounds.width - bw) / 2 : max(bounds.width - bw, min(0, ox))
        oy = bh <= bounds.height ? (bounds.height - bh) / 2 : max(bounds.height - bh, min(0, oy))
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        imageLayer.frame = CGRect(x: ox, y: oy, width: bw, height: bh)
        CATransaction.commit()
    }

    private func toFb(_ p: CGPoint) -> (Int, Int) {
        (Int(((p.x - ox) / scale).rounded()), Int(((p.y - oy) / scale).rounded()))
    }

    private func pointer(_ buttons: Int, _ p: CGPoint) {
        let (x, y) = toFb(p)
        rfb.pointer(buttons, x, y)
    }

    // MARK: touch

    override func touchesBegan(_ set: Set<UITouch>, with event: UIEvent?) {
        guard fbW > 0 else { return }
        for t in set {
            if t.type == .indirectPointer {   // mouse o trackpad: clic diretti, destro con il tasto secondario
                pointerButtons = event?.buttonMask.contains(.secondary) == true ? 4 : 1
                pointer(pointerButtons, t.location(in: self))
                continue
            }
            touches.append(t)
            if touches.count == 1 {
                down = t.location(in: self)
                dragging = false; longDone = false; multi = false
                pointer(0, down)   // sposta il puntatore lì
                let work = DispatchWorkItem { [weak self] in self?.longPressed() }
                longPress = work
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.55, execute: work)
            } else if touches.count == 2 {
                multi = true
                longPress?.cancel()
                if dragging {   // un trascinamento in corso finisce qui
                    pointer(0, touches[0].location(in: self))
                    dragging = false
                }
                let (c, dist) = pinch()
                lastY = c.y; startCy = c.y
                scrollAcc = 0
                twoFinger = 0
                startDist = dist
                startZoom = zoom
                gfx = (c.x - ox) / scale   // punto dello schermo del PC sotto le dita
                gfy = (c.y - oy) / scale
            }
        }
    }

    private func pinch() -> (CGPoint, CGFloat) {
        let a = touches[0].location(in: self), b = touches[1].location(in: self)
        return (CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2), hypot(a.x - b.x, a.y - b.y))
    }

    private func longPressed() {
        guard !dragging, !multi, touches.count == 1 else { return }
        longDone = true
        pointer(4, down)
        pointer(0, down)
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    override func touchesMoved(_ set: Set<UITouch>, with event: UIEvent?) {
        if let t = set.first(where: { $0.type == .indirectPointer }) {
            pointer(pointerButtons, t.location(in: self))
            return
        }
        guard !touches.isEmpty else { return }
        if multi && touches.count >= 2 {
            let (c, dist) = pinch()
            if twoFinger == 0 {
                if abs(dist - startDist) > 24 { twoFinger = 1 } else if abs(c.y - startCy) > 16 { twoFinger = 2; lastY = c.y }
            }
            if twoFinger == 1 {   // pizzica = zoom, sposta le dita = scorri la vista
                zoom = max(1, min(4, startZoom * dist / max(1, startDist)))
                let sc = fit * zoom
                ox = c.x - gfx * sc
                oy = c.y - gfy * sc
                place()
                return
            }
            guard twoFinger == 2 else { return }
            scrollAcc += c.y - lastY
            lastY = c.y
            let p = CGPoint(x: touches[0].location(in: self).x, y: c.y)
            while abs(scrollAcc) > 28 {
                pointer(scrollAcc > 0 ? 8 : 16, p)   // dita in giù = contenuto in su
                pointer(0, p)
                scrollAcc -= scrollAcc > 0 ? 28 : -28
            }
            return
        }
        guard !multi, !longDone, let t = touches.first else { return }
        let p = t.location(in: self)
        if !dragging && hypot(p.x - down.x, p.y - down.y) > 10 {
            dragging = true
            longPress?.cancel()
            pointer(1, down)   // premi dove è iniziato il trascinamento
        }
        if dragging { pointer(1, p) }
    }

    override func touchesEnded(_ set: Set<UITouch>, with event: UIEvent?) {
        finish(set, cancelled: false)
    }

    override func touchesCancelled(_ set: Set<UITouch>, with event: UIEvent?) {
        finish(set, cancelled: true)
    }

    private func finish(_ set: Set<UITouch>, cancelled: Bool) {
        if let t = set.first(where: { $0.type == .indirectPointer }) {
            pointerButtons = 0
            pointer(0, t.location(in: self))
        }
        let ending = set.filter { $0.type != .indirectPointer }
        guard !ending.isEmpty else { return }
        let wasLast = touches.allSatisfy { ending.contains($0) }
        if wasLast, let t = touches.first(where: { ending.contains($0) }) {
            longPress?.cancel()
            let p = t.location(in: self)
            if dragging {
                pointer(0, p)
            } else if !cancelled && !longDone && !multi {
                pointer(1, down)
                pointer(0, down)
            }
            dragging = false
        }
        touches.removeAll { ending.contains($0) }
    }

    @objc private func hover(_ g: UIHoverGestureRecognizer) {
        guard fbW > 0, g.state == .began || g.state == .changed else { return }
        pointer(pointerButtons, g.location(in: self))
    }

    private var wheelAcc: CGFloat = 0
    @objc private func wheel(_ g: UIPanGestureRecognizer) {
        guard fbW > 0 else { return }
        if g.state == .began { wheelAcc = 0 }
        wheelAcc += g.translation(in: self).y
        g.setTranslation(.zero, in: self)
        let p = g.location(in: self)
        while abs(wheelAcc) > 28 {
            pointer(wheelAcc > 0 ? 8 : 16, p)
            pointer(0, p)
            wheelAcc -= wheelAcc > 0 ? 28 : -28
        }
    }

    // MARK: tastiera a schermo (UIKeyInput): i caratteri arrivano al PC come tasti VNC

    override var canBecomeFirstResponder: Bool { true }
    var hasText: Bool { true }   // così Cancella arriva sempre
    var autocorrectionType: UITextAutocorrectionType = .no
    var autocapitalizationType: UITextAutocapitalizationType = .none
    var spellCheckingType: UITextSpellCheckingType = .no
    var smartQuotesType: UITextSmartQuotesType = .no
    var smartDashesType: UITextSmartDashesType = .no
    var smartInsertDeleteType: UITextSmartInsertDeleteType = .no
    var keyboardAppearance: UIKeyboardAppearance = .dark
    var keyboardType: UIKeyboardType = .asciiCapable

    func toggleKeyboard() {
        if isFirstResponder {
            resignFirstResponder()
            next?.becomeFirstResponder()   // il controller continua a ricevere la tastiera fisica
        } else {
            becomeFirstResponder()
        }
    }

    func insertText(_ text: String) {
        for u in text.unicodeScalars { rfb.tap(FbView.keysym(u)) }
    }

    func deleteBackward() { rfb.tap(0xFF08) }

    static func keysym(_ u: Unicode.Scalar) -> UInt32 {
        switch u {
        case "\n", "\r": return 0xFF0D
        case "\t": return 0xFF09
        default: return u.value < 0x100 ? u.value : 0x0100_0000 | u.value
        }
    }

    override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        if !handlePresses(presses, down: true) { super.pressesBegan(presses, with: event) }
    }

    override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        if !handlePresses(presses, down: false) { super.pressesEnded(presses, with: event) }
    }

    // MARK: tastiera fisica

    private static let special: [UIKeyboardHIDUsage: UInt32] = [
        .keyboardReturnOrEnter: 0xFF0D, .keypadEnter: 0xFF0D, .keyboardEscape: 0xFF1B,
        .keyboardDeleteOrBackspace: 0xFF08, .keyboardTab: 0xFF09, .keyboardDeleteForward: 0xFFFF,
        .keyboardLeftArrow: 0xFF51, .keyboardUpArrow: 0xFF52, .keyboardRightArrow: 0xFF53, .keyboardDownArrow: 0xFF54,
        .keyboardHome: 0xFF50, .keyboardEnd: 0xFF57, .keyboardPageUp: 0xFF55, .keyboardPageDown: 0xFF56,
        .keyboardInsert: 0xFF63,
        .keyboardF1: 0xFFBE, .keyboardF2: 0xFFBF, .keyboardF3: 0xFFC0, .keyboardF4: 0xFFC1, .keyboardF5: 0xFFC2,
        .keyboardF6: 0xFFC3, .keyboardF7: 0xFFC4, .keyboardF8: 0xFFC5, .keyboardF9: 0xFFC6, .keyboardF10: 0xFFC7,
        .keyboardF11: 0xFFC8, .keyboardF12: 0xFFC9,
        .keyboardLeftControl: 0xFFE3, .keyboardRightControl: 0xFFE4, .keyboardLeftAlt: 0xFFE9, .keyboardRightAlt: 0xFFEA,
        .keyboardLeftGUI: 0xFFEB, .keyboardRightGUI: 0xFFEC,
    ]

    /// Manda i tasti premuti sulla tastiera fisica come tasti VNC (premuto e rilasciato); true se gestiti.
    /// Shift non si manda: il carattere arriva già maiuscolo o con il simbolo giusto.
    func handlePresses(_ presses: Set<UIPress>, down isDown: Bool) -> Bool {
        guard fbW > 0 else { return false }
        var handled = false
        for press in presses {
            guard let key = press.key else { continue }
            if !isDown {
                if let ks = keysDown.removeValue(forKey: key.keyCode) { rfb.key(ks, down: false); handled = true }
                continue
            }
            var ks = FbView.special[key.keyCode]
            if ks == nil {
                let withCommand = !key.modifierFlags.intersection([.control, .command]).isEmpty
                let chars = withCommand ? key.charactersIgnoringModifiers : key.characters
                if let u = chars.unicodeScalars.first, chars.unicodeScalars.count == 1, u.value >= 0x20, u.value != 0x7F { ks = FbView.keysym(u) }
            }
            guard let ks else { continue }
            keysDown[key.keyCode] = ks
            rfb.key(ks, down: true)
            handled = true
        }
        return handled
    }
}

/// Il display link tiene un riferimento forte al target: così la vista non resta in memoria.
private final class WeakTarget: NSObject {
    weak var view: FbView?
    init(_ v: FbView) { view = v }
    @objc func tick() { view?.renderFrame() }
}
