/*
 * Client RFB (VNC) 3.3/3.7/3.8 minimo per lo schermo virtuale di krfb-virtualmonitor, come Rfb.java
 * dell'app Android. Formato pixel 32 bit little endian (BGRX); codifiche ZRLE, CopyRect, Raw e DesktopSize.
 * Socket POSIX: un thread legge (loop), una coda seriale invia mouse e tastiera.
 */
import Foundation
import zlib

enum RfbError: LocalizedError {
    case io(String)
    case auth(String)
    var errorDescription: String? {
        switch self { case .io(let m), .auth(let m): return m }
    }
}

final class Rfb {
    /// Chiamate dal thread di rete.
    var onResize: ((Int, Int) -> Void)?
    var onUpdate: ((Int, Int, Int, Int) -> Void)?

    private(set) var width = 0, height = 0
    private(set) var name = ""
    /// Framebuffer 0xFFRRGGBB (in memoria B, G, R, X). Si legge e si scrive solo con `lock`.
    private(set) var fb: UnsafeMutablePointer<UInt32>?
    let lock = NSLock()

    private var fd: Int32 = -1
    private var closed = false
    private let sendQueue = DispatchQueue(label: "org.horizon.kinect.rfb-send")

    private var rbuf = UnsafeMutablePointer<UInt8>.allocate(capacity: 1 << 16)
    private let rcap = 1 << 16
    private var rpos = 0, rlen = 0

    private var zs = z_stream()
    private var zReady = false
    private var zin = UnsafeMutablePointer<UInt8>.allocate(capacity: 1 << 16)
    private var zinCap = 1 << 16
    private var zdata = UnsafeMutablePointer<UInt8>.allocate(capacity: 1 << 16)
    private var zcap = 1 << 16
    private var zpos = 0, zlen = 0

    deinit {
        if fd >= 0 { Darwin.close(fd) }
        if zReady { inflateEnd(&zs) }
        rbuf.deallocate(); zin.deallocate(); zdata.deallocate()
        fb?.deallocate()
    }

    // MARK: - collegamento

    func connect(host: String, port: Int, password: String) throws {
        fd = try Rfb.open(host: host, port: port, timeoutMs: 6000)

        let v = String(decoding: try bytes(12), as: UTF8.self)
        guard v.hasPrefix("RFB "), let m = Int(v.dropFirst(8).prefix(3)) else { throw RfbError.io("non è un server VNC") }
        let minor = m >= 8 ? 8 : m >= 7 ? 7 : 3
        try write(Array(String(format: "RFB 003.%03d\n", minor).utf8))

        var type = 0
        if minor >= 7 {
            let n = try u8()
            if n == 0 { throw RfbError.io(try reason()) }
            for _ in 0..<n {
                let t = try u8()
                if t == 2 || (t == 1 && type == 0) { type = t }
            }
            if type == 0 { throw RfbError.io("sicurezza VNC non supportata") }
            try write([UInt8(type)])
        } else {
            type = Int(try s32())
            if type == 0 { throw RfbError.io(try reason()) }
        }
        if type == 2 {
            let challenge = try bytes(16)
            try write(Des.vncResponse(password: password, challenge: challenge))
        }
        if type == 2 || minor >= 8 {
            if try s32() != 0 { throw RfbError.auth(minor >= 8 ? (try reason()) : "codice errato") }
        }

        try write([1])   // ClientInit: condiviso
        let w = try u16(), h = try u16()
        _ = try bytes(16)   // formato pixel del server (lo sostituiamo)
        name = String(decoding: try bytes(Int(try u32())), as: UTF8.self)
        resize(w, h)

        // SetPixelFormat: 32 bpp, profondità 24, little endian, colore vero, R<<16 G<<8 B
        var msg: [UInt8] = [0, 0, 0, 0, 32, 24, 0, 1, 0, 255, 0, 255, 0, 255, 16, 8, 0, 0, 0, 0]
        // SetEncodings: ZRLE, CopyRect, Raw, DesktopSize
        let enc: [Int32] = [16, 1, 0, -223]
        msg += [2, 0, 0, UInt8(enc.count)]
        for e in enc { msg += be32(UInt32(bitPattern: e)) }
        msg += updateRequest(incremental: false)
        try write(msg)
    }

    /// Chiude la connessione: il loop finisce con un errore che si può ignorare.
    func close() {
        closed = true
        if fd >= 0 { shutdown(fd, SHUT_RDWR) }
    }

    var isClosed: Bool { closed }

    /// Legge i messaggi del server finché la connessione resta aperta.
    func loop() throws {
        while !closed {
            let t = try u8()
            switch t {
            case 0:
                try frameUpdate()
                send(updateRequest(incremental: true))   // dalla coda di invio: i messaggi non si mescolano
            case 1: _ = try u8(); _ = try u16(); try skip(6 * (try u16()))
            case 2: break   // campanello
            case 3: try skip(3); try skip(Int(try u32()))
            default: throw RfbError.io("messaggio VNC sconosciuto: \(t)")
            }
        }
    }

    // MARK: - invio (qualsiasi thread)

    /// buttons: bit0 sinistro, bit1 centrale, bit2 destro, bit3/bit4 rotella su/giù.
    func pointer(_ buttons: Int, _ x: Int, _ y: Int) {
        let x = max(0, min(width - 1, x)), y = max(0, min(height - 1, y))
        send([5, UInt8(buttons & 0xFF), UInt8(x >> 8 & 0xFF), UInt8(x & 0xFF), UInt8(y >> 8 & 0xFF), UInt8(y & 0xFF)])
    }

    func key(_ keysym: UInt32, down: Bool) {
        send([4, down ? 1 : 0, 0, 0] + be32(keysym))
    }

    func tap(_ keysym: UInt32) {
        send([4, 1, 0, 0] + be32(keysym) + [4, 0, 0, 0] + be32(keysym))
    }

    private func send(_ b: [UInt8]) {
        sendQueue.async { [self] in
            if !closed { try? write(b) }
        }
    }

    // MARK: - aggiornamenti dello schermo

    private func updateRequest(incremental: Bool) -> [UInt8] {
        [3, incremental ? 1 : 0, 0, 0, 0, 0, UInt8(width >> 8 & 0xFF), UInt8(width & 0xFF), UInt8(height >> 8 & 0xFF), UInt8(height & 0xFF)]
    }

    private func resize(_ w: Int, _ h: Int) {
        lock.lock()
        fb?.deallocate()
        width = w; height = h
        fb = UnsafeMutablePointer<UInt32>.allocate(capacity: max(1, w * h))
        fb!.initialize(repeating: 0xFF000000, count: max(1, w * h))
        lock.unlock()
        onResize?(w, h)
    }

    private func frameUpdate() throws {
        _ = try u8()
        let n = try u16()
        for _ in 0..<n {
            let x = try u16(), y = try u16(), w = try u16(), h = try u16()
            let enc = try s32()
            if enc == -223 { resize(w, h); continue }
            guard x + w <= width, y + h <= height else { throw RfbError.io("rettangolo fuori dallo schermo") }
            switch enc {
            case 0: try raw(x, y, w, h)
            case 1: try copyRect(x, y, w, h)
            case 16: try zrle(x, y, w, h)
            default: throw RfbError.io("codifica VNC non supportata: \(enc)")
            }
            onUpdate?(x, y, w, h)
        }
    }

    private func raw(_ x: Int, _ y: Int, _ w: Int, _ h: Int) throws {
        let row = UnsafeMutablePointer<UInt8>.allocate(capacity: max(1, w * 4))
        defer { row.deallocate() }
        for j in 0..<h {
            try readExact(row, w * 4)
            lock.lock()
            let o = fb! + (y + j) * width + x
            for i in 0..<w {
                let p = row + i * 4
                o[i] = 0xFF000000 | UInt32(p[2]) << 16 | UInt32(p[1]) << 8 | UInt32(p[0])
            }
            lock.unlock()
        }
    }

    private func copyRect(_ x: Int, _ y: Int, _ w: Int, _ h: Int) throws {
        let sx = try u16(), sy = try u16()
        guard sx + w <= width, sy + h <= height else { throw RfbError.io("CopyRect fuori dallo schermo") }
        lock.lock(); defer { lock.unlock() }
        let f = fb!
        let tmp = UnsafeMutablePointer<UInt32>.allocate(capacity: max(1, w * h))
        defer { tmp.deallocate() }
        for j in 0..<h { (tmp + j * w).update(from: f + (sy + j) * width + sx, count: w) }
        for j in 0..<h { (f + (y + j) * width + x).update(from: tmp + j * w, count: w) }
    }

    // MARK: - ZRLE

    private func zrle(_ x: Int, _ y: Int, _ w: Int, _ h: Int) throws {
        let len = Int(try u32())
        if len > zinCap {
            zin.deallocate()
            zinCap = len
            zin = UnsafeMutablePointer<UInt8>.allocate(capacity: len)
        }
        try readExact(zin, len)
        try inflateInput(len)

        lock.lock(); defer { lock.unlock() }
        let f = fb!, W = width
        var pal = [UInt32](repeating: 0, count: 128)
        var ty = y
        while ty < y + h {
            let th = min(64, y + h - ty)
            var tx = x
            while tx < x + w {
                let tw = min(64, x + w - tx)
                let sub = try zu8(), rle = sub & 128, ps = sub & 127
                for i in 0..<ps { pal[i] = try cpixel() }
                if rle == 0 {
                    if ps == 0 {
                        for j in 0..<th {
                            let o = f + (ty + j) * W + tx
                            for i in 0..<tw { o[i] = try cpixel() }
                        }
                    } else if ps == 1 {
                        for j in 0..<th { (f + (ty + j) * W + tx).update(repeating: pal[0], count: tw) }
                    } else {
                        let bits = ps == 2 ? 1 : ps <= 4 ? 2 : 4, mask = (1 << bits) - 1
                        for j in 0..<th {
                            let o = f + (ty + j) * W + tx
                            var b = 0, nb = 0
                            for i in 0..<tw {
                                if nb == 0 { b = try zu8(); nb = 8 }
                                nb -= bits
                                o[i] = pal[(b >> nb) & mask]
                            }
                        }
                    }
                } else {
                    let total = tw * th
                    var k = 0
                    while k < total {
                        var color: UInt32, run = 1
                        if ps == 0 {
                            color = try cpixel()
                            run = try runLength()
                        } else {
                            let idx = try zu8()
                            if idx & 128 != 0 { run = try runLength() }
                            color = pal[idx & 127]
                        }
                        let e = min(total, k + run)
                        while k < e {
                            f[(ty + k / tw) * W + tx + k % tw] = color
                            k += 1
                        }
                    }
                }
                tx += 64
            }
            ty += 64
        }
    }

    /// Il flusso zlib è unico per tutta la connessione: si decomprime ciò che arriva con questo rettangolo.
    private func inflateInput(_ len: Int) throws {
        if !zReady {
            guard inflateInit_(&zs, zlibVersion(), Int32(MemoryLayout<z_stream>.size)) == Z_OK else {
                throw RfbError.io("zlib non disponibile")
            }
            zReady = true
        }
        zs.next_in = zin
        zs.avail_in = uInt(len)
        zlen = 0
        repeat {
            if zlen == zcap {
                let bigger = UnsafeMutablePointer<UInt8>.allocate(capacity: zcap * 2)
                bigger.update(from: zdata, count: zlen)
                zdata.deallocate()
                zdata = bigger
                zcap *= 2
            }
            zs.next_out = zdata + zlen
            zs.avail_out = uInt(zcap - zlen)
            let r = inflate(&zs, Z_SYNC_FLUSH)
            if r != Z_OK && r != Z_BUF_ERROR && r != Z_STREAM_END { throw RfbError.io("dati ZRLE danneggiati") }
            zlen = zcap - Int(zs.avail_out)
            if r == Z_BUF_ERROR && zs.avail_out > 0 { break }
        } while zs.avail_in > 0 || zs.avail_out == 0
        zpos = 0
    }

    private func runLength() throws -> Int {
        var n = 1, b = 0
        repeat { b = try zu8(); n += b } while b == 255
        return n
    }

    @inline(__always) private func zu8() throws -> Int {
        guard zpos < zlen else { throw RfbError.io("ZRLE troncato") }
        defer { zpos += 1 }
        return Int(zdata[zpos])
    }

    @inline(__always) private func cpixel() throws -> UInt32 {   // 3 byte: B, G, R
        guard zpos + 3 <= zlen else { throw RfbError.io("ZRLE troncato") }
        let p = zdata + zpos
        zpos += 3
        return 0xFF000000 | UInt32(p[2]) << 16 | UInt32(p[1]) << 8 | UInt32(p[0])
    }

    // MARK: - lettura e scrittura

    private func readExact(_ p: UnsafeMutablePointer<UInt8>, _ n: Int) throws {
        var got = 0
        while got < n {
            if rpos < rlen {
                let c = min(n - got, rlen - rpos)
                (p + got).update(from: rbuf + rpos, count: c)
                rpos += c; got += c
                continue
            }
            let direct = n - got >= rcap
            let r = direct ? Darwin.read(fd, p + got, n - got) : Darwin.read(fd, rbuf, rcap)
            if r < 0 && errno == EINTR { continue }
            if r <= 0 { throw RfbError.io(closed ? "chiuso" : "il PC ha chiuso la connessione") }
            if direct { got += r } else { rpos = 0; rlen = r }
        }
    }

    private func bytes(_ n: Int) throws -> [UInt8] {
        var a = [UInt8](repeating: 0, count: n)
        if n > 0 { try a.withUnsafeMutableBufferPointer { try readExact($0.baseAddress!, n) } }
        return a
    }

    private func skip(_ n: Int) throws {
        var left = n
        let tmp = UnsafeMutablePointer<UInt8>.allocate(capacity: 4096)
        defer { tmp.deallocate() }
        while left > 0 {
            let c = min(left, 4096)
            try readExact(tmp, c)
            left -= c
        }
    }

    private func u8() throws -> Int { Int(try bytes(1)[0]) }
    private func u16() throws -> Int { let b = try bytes(2); return Int(b[0]) << 8 | Int(b[1]) }
    private func u32() throws -> UInt32 {
        let b = try bytes(4)
        return UInt32(b[0]) << 24 | UInt32(b[1]) << 16 | UInt32(b[2]) << 8 | UInt32(b[3])
    }
    private func s32() throws -> Int32 { Int32(bitPattern: try u32()) }

    private func reason() throws -> String {
        String(decoding: try bytes(Int(try u32())), as: UTF8.self)
    }

    private func be32(_ v: UInt32) -> [UInt8] {
        [UInt8(v >> 24 & 0xFF), UInt8(v >> 16 & 0xFF), UInt8(v >> 8 & 0xFF), UInt8(v & 0xFF)]
    }

    private func write(_ b: [UInt8]) throws {
        try b.withUnsafeBufferPointer { buf in
            var off = 0
            while off < buf.count {
                let r = Darwin.write(fd, buf.baseAddress! + off, buf.count - off)
                if r < 0 && errno == EINTR { continue }
                if r <= 0 { throw RfbError.io("invio non riuscito") }
                off += r
            }
        }
    }

    /// Apre una connessione TCP con un tempo massimo (IPv4 o IPv6).
    private static func open(host: String, port: Int, timeoutMs: Int32) throws -> Int32 {
        var hints = addrinfo()
        hints.ai_family = AF_UNSPEC
        hints.ai_socktype = SOCK_STREAM
        var res: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, String(port), &hints, &res) == 0, let first = res else {
            throw RfbError.io("indirizzo non valido: \(host)")
        }
        defer { freeaddrinfo(first) }
        var lastError = "PC non raggiungibile"
        var ai: UnsafeMutablePointer<addrinfo>? = first
        while let a = ai {
            ai = a.pointee.ai_next
            let s = socket(a.pointee.ai_family, a.pointee.ai_socktype, a.pointee.ai_protocol)
            if s < 0 { continue }
            var one: Int32 = 1
            setsockopt(s, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
            setsockopt(s, Int32(IPPROTO_TCP), TCP_NODELAY, &one, socklen_t(MemoryLayout<Int32>.size))
            let flags = fcntl(s, F_GETFL)
            _ = fcntl(s, F_SETFL, flags | O_NONBLOCK)
            var ok = Darwin.connect(s, a.pointee.ai_addr, a.pointee.ai_addrlen) == 0
            if !ok && errno == EINPROGRESS {
                var p = pollfd(fd: s, events: Int16(POLLOUT), revents: 0)
                if poll(&p, 1, timeoutMs) == 1 {
                    var err: Int32 = 0
                    var len = socklen_t(MemoryLayout<Int32>.size)
                    getsockopt(s, SOL_SOCKET, SO_ERROR, &err, &len)
                    ok = err == 0
                    if !ok { lastError = err == ECONNREFUSED ? "il PC non accetta la connessione: Horizon Kinect è avviato?" : String(cString: strerror(err)) }
                } else {
                    lastError = "il PC non risponde"
                }
            }
            if ok {
                _ = fcntl(s, F_SETFL, flags & ~O_NONBLOCK)
                return s
            }
            Darwin.close(s)
        }
        throw RfbError.io(lastError)
    }
}
