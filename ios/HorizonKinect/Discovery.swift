/*
 * Ricerca dei PC con Horizon Kinect attivo. Sul PC (apps/kinect/main.py) Horizon Kinect risponde a "HZK?"
 * sulla porta UDP 47800 con un JSON {"app":"horizon-kinect","name":…,"port":…,"w":…,"h":…}.
 * iOS non permette il broadcast senza un permesso speciale di Apple, quindi l'app chiede "HZK?" a ogni
 * indirizzo della rete locale (al massimo un /24 per interfaccia) e ascolta le risposte dirette.
 */
import Foundation

struct FoundPC: Identifiable, Equatable {
    let addr: String
    let name: String
    let port: Int
    let w: Int, h: Int
    var id: String { addr }
}

final class Discovery: ObservableObject {
    static let port: UInt16 = 47800

    @Published private(set) var pcs: [FoundPC] = []
    private var generation = 0   // ogni start() ha il suo thread; stop() o un nuovo start() lo fermano
    private let lock = NSLock()
    private var running: Bool { lock.withLock { generation == myGeneration[Thread.current] } }
    private var myGeneration: [Thread: Int] = [:]

    func start() {
        lock.lock()
        generation += 1
        let g = generation
        let t = Thread { [weak self] in self?.run() }
        t.name = "horizon-kinect-discovery"
        myGeneration[t] = g
        lock.unlock()
        t.start()
    }

    func stop() { lock.withLock { generation += 1 } }

    private func run() {
        defer { lock.withLock { myGeneration[Thread.current] = nil } }
        let s = socket(AF_INET, SOCK_DGRAM, Int32(IPPROTO_UDP))
        guard s >= 0 else { return }
        defer { close(s) }
        var one: Int32 = 1
        setsockopt(s, SOL_SOCKET, SO_BROADCAST, &one, socklen_t(MemoryLayout<Int32>.size))
        var local = sockaddr_in()
        local.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        local.sin_family = sa_family_t(AF_INET)
        local.sin_addr.s_addr = INADDR_ANY
        local.sin_port = 0   // porta qualsiasi: il PC risponde all'indirizzo e alla porta di chi chiede
        withUnsafePointer(to: &local) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { _ = bind(s, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        _ = fcntl(s, F_SETFL, fcntl(s, F_GETFL) | O_NONBLOCK)

        var last = Date.distantPast
        var buf = [UInt8](repeating: 0, count: 1024)
        while running {
            if Date().timeIntervalSince(last) > 3 {
                last = Date()
                ask(s)
            }
            var p = pollfd(fd: s, events: Int16(POLLIN), revents: 0)
            guard poll(&p, 1, 300) > 0 else { continue }
            var from = sockaddr_in()
            var len = socklen_t(MemoryLayout<sockaddr_in>.size)
            let n = withUnsafeMutablePointer(to: &from) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { recvfrom(s, &buf, buf.count, 0, $0, &len) }
            }
            guard n > 0, buf[0] == UInt8(ascii: "{") else { continue }
            guard let o = try? JSONSerialization.jsonObject(with: Data(buf[0..<n])) as? [String: Any],
                  o["app"] as? String == "horizon-kinect" else { continue }
            let addr = String(cString: inet_ntoa(from.sin_addr))
            let pc = FoundPC(addr: addr, name: o["name"] as? String ?? addr, port: o["port"] as? Int ?? 5900,
                             w: o["w"] as? Int ?? 0, h: o["h"] as? Int ?? 0)
            DispatchQueue.main.async { [weak self] in
                guard let self else { return }
                if let i = self.pcs.firstIndex(where: { $0.addr == addr }) {
                    if self.pcs[i] != pc { self.pcs[i] = pc }
                } else {
                    self.pcs.append(pc)
                }
            }
        }
    }

    /// Manda "HZK?" a ogni indirizzo delle reti locali (e al broadcast, se iOS lo permette).
    private func ask(_ s: Int32) {
        var targets: [UInt32] = [0xFFFFFFFF]
        for (addr, mask) in Discovery.localNetworks() {
            let m = max(mask, 0xFFFFFF00)          // al massimo 254 indirizzi per rete
            let net = addr & m, bcast = net | ~m
            targets.append(bcast)
            if net + 1 < bcast { targets += Array(net + 1 ..< bcast) }
        }
        let msg = Array("HZK?".utf8)
        for (i, t) in targets.enumerated() {
            guard running else { return }
            var to = sockaddr_in()
            to.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
            to.sin_family = sa_family_t(AF_INET)
            to.sin_port = Discovery.port.bigEndian
            to.sin_addr.s_addr = t.bigEndian
            withUnsafePointer(to: &to) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    _ = sendto(s, msg, msg.count, 0, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
                }
            }
            if i % 32 == 31 { usleep(4000) }   // senza riempire il buffer della scheda di rete
        }
    }

    /// Indirizzi IPv4 (ordine host) e maschere delle interfacce attive, escluso il loopback.
    static func localNetworks() -> [(UInt32, UInt32)] {
        var list: [(UInt32, UInt32)] = []
        var ifa: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifa) == 0, let first = ifa else { return list }
        defer { freeifaddrs(first) }
        var p: UnsafeMutablePointer<ifaddrs>? = first
        while let i = p {
            p = i.pointee.ifa_next
            let flags = Int32(i.pointee.ifa_flags)
            guard flags & IFF_UP != 0, flags & IFF_LOOPBACK == 0,
                  let a = i.pointee.ifa_addr, a.pointee.sa_family == sa_family_t(AF_INET),
                  let m = i.pointee.ifa_netmask else { continue }
            let addr = a.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) }
            let mask = m.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) }
            // solo reti private (casa, ufficio, hotspot del telefono): non si interroga mai Internet
            let priv = addr >> 24 == 10 || addr >> 20 == 0xAC1 || addr >> 16 == 0xC0A8 || addr >> 22 == 0x191
            if priv && !list.contains(where: { $0.0 & 0xFFFFFF00 == addr & 0xFFFFFF00 }) { list.append((addr, mask)) }
        }
        return list
    }
}
