// Prova automatica di Horizon Kinect per Linux (test/kinect-linux-test.sh):
// 1) trova il PC finto in rete (UDP 47800), 2) si collega al suo VNC con il codice,
// 3) controlla che arrivi l'immagine, 4) manda un tocco e un testo, poi esce con 0 (riuscita) o 1.
import QtQuick 2.15
import QtQuick.Window 2.15
import Horizon.Kinect 1.0

Window {
    width: 960; height: 600; visible: true
    property string code: Qt.application.arguments.length > 1 ? Qt.application.arguments[1] : "12345678"
    function fail(why) { console.log("PROVA NON RIUSCITA:", why); Qt.exit(1) }

    Discovery {
        id: disc
        Component.onCompleted: start()
        onPcsChanged: if (pcs.length && !view.active && !connecting.running) {
            var pc = pcs[0];
            console.log("trovato:", JSON.stringify(pc));
            connecting.start();
            view.connectTo(pc.addr, pc.port, code);
        }
    }
    Timer { id: connecting; interval: 1 }
    VncView {
        id: view
        anchors.fill: parent
        onStatusChanged: console.log("stato:", status, "attivo:", active, "schermo:", remoteSize.width + "x" + remoteSize.height)
        onEnded: fail("collegamento chiuso: " + why)
    }
    Timer {
        interval: 6000; repeat: true; running: true
        property int n: 0
        onTriggered: {
            n++;
            if (view.active && view.remoteSize.width > 0) {
                view.sendText("ciao");
                view.sendKeysym(0xff0d);
                if (!view.saveFrame("/out/kinect-linux.png")) fail("immagine non salvata"); else { console.log("PROVA RIUSCITA"); Qt.exit(0) }
                running = false;
            } else if (n > 5) fail("nessuna immagine dal PC dopo 30 s (pc trovati: " + disc.pcs.length + ")");
        }
    }
}
