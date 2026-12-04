/*
 * Horizon Kinect per iPhone e iPad: sceglie il PC e il codice, poi apre lo schermo (ViewerController).
 * Stessa pagina dell'app Android (MainActivity.java), con i colori di Horizon OS.
 */
import SwiftUI

@main
struct HorizonKinectApp: App {
    var body: some Scene {
        WindowGroup { HomeView().preferredColorScheme(.dark) }
    }
}

enum Hz {
    static let accent = Color(red: 0xCC / 255, green: 0x4D / 255, blue: 0xF0 / 255)
    static let text = Color(red: 0xF3 / 255, green: 0xE6 / 255, blue: 0xF7 / 255)
    static let sub = Color(red: 0xBF / 255, green: 0xA9 / 255, blue: 0xCC / 255)
    static let bg = Color(red: 0x12 / 255, green: 0x08 / 255, blue: 0x18 / 255)
    static let card = Color(red: 0x1F / 255, green: 0x12 / 255, blue: 0x29 / 255)
    static let line = Color(red: 0x3A / 255, green: 0x24 / 255, blue: 0x48 / 255)
    static let hint = Color(red: 0x8E / 255, green: 0x7A / 255, blue: 0x9B / 255)
}

struct Connection: Identifiable {
    let id = UUID()
    let host: String
    let port: Int
    let code: String
}

struct HomeView: View {
    @StateObject private var discovery = Discovery()
    @Environment(\.scenePhase) private var phase
    @Environment(\.openURL) private var openURL
    @AppStorage("host") private var host = ""
    @AppStorage("upd_check") private var lastCheck = 0.0
    @State private var code = ""
    @State private var connection: Connection?
    @State private var alert: String?
    @FocusState private var codeFocused: Bool
    @State private var updText = "Versione \(Updater.currentVersion)."
    @State private var update: Updater.Release?
    @State private var updBusy = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                Text("Horizon Kinect").font(.system(size: 34, weight: .bold)).foregroundStyle(Hz.text)
                Text("Usa questo iPhone o iPad come secondo schermo del PC con Horizon OS. Sul PC apri Horizon Kinect e premi Avvia.")
                    .foregroundStyle(Hz.sub)

                section("PC trovati nella rete")
                if discovery.pcs.isEmpty {
                    Text("Cerco i PC… Controlla che PC e \(UIDevice.current.userInterfaceIdiom == .pad ? "iPad" : "iPhone") siano sulla stessa rete Wi-Fi e che Horizon Kinect possa usare la rete locale (Impostazioni → Privacy → Rete locale).")
                        .foregroundStyle(Hz.sub)
                }
                ForEach(discovery.pcs) { pc in
                    Button {
                        host = pc.addr + (pc.port != 5900 ? ":\(pc.port)" : "")
                        codeFocused = true
                    } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(pc.name).font(.system(size: 19, weight: .bold)).foregroundStyle(Hz.text)
                            Text("\(pc.addr)  ·  schermo \(pc.w) × \(pc.h)  ·  tocca per scegliere")
                                .font(.system(size: 14)).foregroundStyle(Hz.sub)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 24).padding(.vertical, 16)
                        .background(RoundedRectangle(cornerRadius: 22).fill(Hz.card))
                        .overlay(RoundedRectangle(cornerRadius: 22).stroke(Hz.line))
                    }
                    .buttonStyle(.plain)
                }

                section("Collegati")
                field("Indirizzo del PC (es. 192.168.1.20)", text: $host)
                    .keyboardType(.URL)
                field("Codice mostrato sul PC (8 cifre)", text: $code)
                    .keyboardType(.numberPad)
                    .focused($codeFocused)
                    .onChange(of: code) { v in
                        let d = String(v.filter(\.isNumber).prefix(8))
                        if d != v { code = d }
                    }
                Button(action: connect) {
                    Text("Collegati").font(.system(size: 18, weight: .bold)).foregroundStyle(.white)
                        .padding(.horizontal, 30).padding(.vertical, 14)
                        .background(Capsule().fill(Hz.accent))
                }
                .padding(.top, 10)

                section("Come si usa")
                Text("Tocca = clic   ·   Tieni premuto = clic destro   ·   Trascina = sposta\nDue dita su e giù = scorri   ·   Pizzica = zoom   ·   ⌨ = tastiera   ·   ✕ = scollega\nSu iPad funzionano anche mouse, trackpad e tastiera collegati.")
                    .foregroundStyle(Hz.sub)

                section("Aggiornamenti")
                Text(updText).foregroundStyle(update == nil ? Hz.sub : Hz.text)
                Button {
                    if let u = update { openURL(u.page) } else { checkUpdate(manual: true) }
                } label: {
                    Text(update.map { "Scarica la \($0.version)" } ?? "Cerca aggiornamenti")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(update == nil ? Hz.text : .white)
                        .padding(.horizontal, 26).padding(.vertical, 12)
                        .background(Capsule().fill(update == nil ? Hz.card : Hz.accent))
                        .overlay(Capsule().stroke(update == nil ? Hz.line : .clear))
                }
                .padding(.top, 4)
            }
            .padding(.horizontal, 32).padding(.vertical, 28)
            .frame(maxWidth: 720, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(Hz.bg.ignoresSafeArea())
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {   // il tastierino numerico non ha Invio
                Spacer()
                Button("Collegati", action: connect).bold()
            }
        }
        .tint(Hz.accent)
        .onAppear(perform: appeared)
        .onChange(of: phase) { p in
            if p == .active && connection == nil { discovery.start() } else if p != .active { discovery.stop() }
        }
        .fullScreenCover(item: $connection, onDismiss: { discovery.start() }) { c in
            ViewerScreen(connection: c) { message in
                connection = nil
                if let message { DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { alert = message } }
            }
            .ignoresSafeArea()
        }
        .alert(alert ?? "", isPresented: Binding(get: { alert != nil }, set: { if !$0 { alert = nil } })) {
            Button("OK", role: .cancel) {}
        }
    }

    private func appeared() {
        discovery.start()
        if Date().timeIntervalSince1970 - lastCheck > 6 * 3600 { checkUpdate(manual: false) }
    }

    private func section(_ s: String) -> some View {
        Text(s).font(.system(size: 15, weight: .bold)).foregroundStyle(Hz.accent).padding(.top, 22).padding(.bottom, 4)
    }

    private func field(_ hint: String, text: Binding<String>) -> some View {
        TextField("", text: text, prompt: Text(hint).foregroundColor(Hz.hint))
            .font(.system(size: 18))
            .foregroundStyle(Hz.text)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .padding(.horizontal, 20).padding(.vertical, 14)
            .background(RoundedRectangle(cornerRadius: 22).fill(Hz.card))
            .overlay(RoundedRectangle(cornerRadius: 22).stroke(Hz.line))
    }

    private func connect() {
        var h = host.trimmingCharacters(in: .whitespaces)
        let c = code.trimmingCharacters(in: .whitespaces)
        if h.isEmpty { alert = "Scegli un PC o scrivi il suo indirizzo"; return }
        if c.count < 6 || c.count > 8 { alert = "Scrivi il codice mostrato sul PC"; return }
        var p = 5900
        if let colon = h.lastIndex(of: ":"), h.filter({ $0 == ":" }).count == 1, let n = Int(h[h.index(after: colon)...]) {
            p = n
            h = String(h[..<colon])
        }
        host = h + (p != 5900 ? ":\(p)" : "")
        codeFocused = false
        discovery.stop()
        connection = Connection(host: h, port: p, code: c)
    }

    private func checkUpdate(manual: Bool) {
        guard !updBusy else { return }
        updBusy = true
        if manual { updText = "Cerco aggiornamenti…" }
        Task { @MainActor in
            defer { updBusy = false }
            let v = Updater.currentVersion
            do {
                let r = try await Updater.check()
                lastCheck = Date().timeIntervalSince1970
                if let r {
                    update = r
                    updText = "È disponibile Horizon Kinect \(r.version) (hai la \(v)). Scarica il nuovo .ipa e installalo come il primo, con AltStore o Sideloadly."
                } else if manual {
                    updText = "Versione \(v): è la più recente."
                }
            } catch {
                if manual { updText = "Versione \(v). Impossibile cercare aggiornamenti: controlla la connessione a internet." }
            }
        }
    }
}
