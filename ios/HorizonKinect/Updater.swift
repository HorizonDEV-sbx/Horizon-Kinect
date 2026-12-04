/*
 * Aggiornamenti: cerca nelle release di Horizon-Kinect un asset HorizonKinect-VERSIONE-ios.ipa più nuovo.
 * Su iOS un'app installata con AltStore o Sideloadly non può installarsi da sola: l'app apre la pagina
 * della release e il nuovo .ipa si installa come il primo (AltStore lo aggiorna mantenendo i dati).
 */
import Foundation

enum Updater {
    struct Release {
        let version: String
        let page: URL
    }

    static let releases = URL(string: "https://api.github.com/repos/HorizonDEV-sbx/Horizon-Kinect/releases?per_page=30")!

    static var currentVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    /// La release più nuova con l'app per iOS, se è più recente di questa; nil se non ce n'è.
    static func check() async throws -> Release? {
        var req = URLRequest(url: releases, timeoutInterval: 15)
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard (resp as? HTTPURLResponse)?.statusCode == 200,
              let list = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            throw URLError(.badServerResponse)
        }
        var best: Release?
        for r in list where r["draft"] as? Bool != true && r["prerelease"] as? Bool != true {
            guard let assets = r["assets"] as? [[String: Any]], let page = (r["html_url"] as? String).flatMap(URL.init) else { continue }
            for a in assets {
                guard let name = a["name"] as? String, name.hasPrefix("HorizonKinect-"), name.hasSuffix("-ios.ipa") else { continue }
                let v = String(name.dropFirst("HorizonKinect-".count).dropLast("-ios.ipa".count))
                if newer(v, than: best?.version ?? currentVersion) { best = Release(version: v, page: page) }
            }
        }
        return best
    }

    static func newer(_ a: String, than b: String) -> Bool {
        let x = a.split(separator: ".").map { Int($0) ?? 0 }, y = b.split(separator: ".").map { Int($0) ?? 0 }
        for i in 0..<max(x.count, y.count) {
            let p = i < x.count ? x[i] : 0, q = i < y.count ? y[i] : 0
            if p != q { return p > q }
        }
        return false
    }
}
