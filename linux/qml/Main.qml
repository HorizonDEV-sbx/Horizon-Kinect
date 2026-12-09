// Horizon Kinect per Linux — scegli il PC (trovato in rete o scritto a mano), scrivi il codice di 8 cifre
// che mostra il PC e il tablet diventa il suo secondo schermo. Barra a pillola: tastiera e chiudi.
import QtQuick 2.15
import QtQuick.Window 2.15
import QtQuick.Layouts 1.15
import Horizon.Kinect 1.0

Window {
    id: win
    visible: true
    width: 1200; height: 800
    title: "Horizon Kinect"
    color: "#0d0612"
    readonly property color accent: "#cc4df0"
    readonly property color text: "#f3e6f7"
    readonly property color sub: "#b9a3c4"
    readonly property color card: "#1c1024"
    readonly property real u: Math.max(8, Math.min(width, height) / 90)   // unità di misura
    property string error: ""

    Discovery { id: disc; Component.onCompleted: start() }

    VncView {
        id: view
        anchors.fill: parent
        visible: active
        onEnded: { win.error = why; disc.start(); }
        onActiveChanged: if (active) { win.error = ""; disc.stop(); }
    }

    // ---------------------------------------------------------- scelta del PC
    Flickable {
        anchors.fill: parent
        visible: !view.active
        contentHeight: col.height + 8 * u
        clip: true
        ColumnLayout {
            id: col
            width: Math.min(parent.width - 8 * u, 90 * u)
            x: (parent.width - width) / 2
            y: 6 * u
            spacing: 2.4 * u
            Text { text: "Horizon Kinect"; color: win.text; font.pixelSize: 4.4 * u; font.bold: true }
            Text {
                Layout.fillWidth: true; wrapMode: Text.Wrap; color: win.sub; font.pixelSize: 2 * u
                text: "Sul PC con Horizon OS apri Horizon Kinect e premi Avvia: il PC compare qui sotto. Scegli il PC, scrivi il codice di 8 cifre e il tablet diventa il suo secondo schermo."
            }
            Text { text: disc.searching ? "PC nella rete (cerco…)" : "PC nella rete"; color: win.text; font.pixelSize: 2.4 * u; font.bold: true }
            Repeater {
                model: disc.pcs
                delegate: Rectangle {
                    Layout.fillWidth: true
                    height: 9 * u; radius: height / 2
                    color: host.text.indexOf(modelData.addr) === 0 ? "#3a1a48" : win.card
                    border.color: host.text.indexOf(modelData.addr) === 0 ? win.accent : "#33f3e6f7"
                    Column {
                        anchors { verticalCenter: parent.verticalCenter; left: parent.left; leftMargin: 3.5 * u }
                        Text { text: modelData.name; color: win.text; font.pixelSize: 2.3 * u; font.bold: true }
                        Text { text: modelData.addr + "  ·  schermo " + modelData.w + " × " + modelData.h + "  ·  tocca per scegliere"; color: win.sub; font.pixelSize: 1.7 * u }
                    }
                    MouseArea {
                        anchors.fill: parent
                        onClicked: { host.text = modelData.addr + (modelData.port !== 5900 ? ":" + modelData.port : ""); code.forceActiveFocus(); }
                    }
                }
            }
            Text {
                visible: disc.pcs.length === 0
                Layout.fillWidth: true; wrapMode: Text.Wrap; color: win.sub; font.pixelSize: 1.8 * u
                text: "Nessun PC trovato per ora. Tablet e PC devono essere nella stessa rete Wi-Fi; puoi anche scrivere l'indirizzo del PC qui sotto."
            }
            Text { text: "Indirizzo del PC"; color: win.text; font.pixelSize: 2 * u }
            Field { id: host; placeholder: "es. 192.168.1.20"; Layout.fillWidth: true; hints: Qt.ImhUrlCharactersOnly | Qt.ImhNoPredictiveText }
            Text { text: "Codice (8 cifre, lo mostra il PC)"; color: win.text; font.pixelSize: 2 * u }
            Field { id: code; placeholder: "12345678"; Layout.fillWidth: true; hints: Qt.ImhDigitsOnly; onAccepted: go() }
            Rectangle {
                Layout.preferredWidth: 26 * u; Layout.preferredHeight: 7 * u
                radius: height / 2
                color: ok ? win.accent : "#553d5e"
                readonly property bool ok: host.value.length > 0 && code.value.length >= 6
                Text { anchors.centerIn: parent; text: "Collegati"; color: "white"; font.pixelSize: 2.3 * u; font.bold: true }
                MouseArea { anchors.fill: parent; enabled: parent.ok; onClicked: go() }
            }
            Text { visible: view.status !== "Non collegato" || win.error !== ""; text: win.error || view.status; color: win.error ? "#ff8a9a" : win.sub; font.pixelSize: 1.8 * u; Layout.fillWidth: true; wrapMode: Text.Wrap }
            Text { text: "Horizon Kinect " + appVersion + " per Horizon OS Tablet"; color: "#6f5a78"; font.pixelSize: 1.5 * u }
        }
    }

    function go() {
        var h = host.value.trim(), port = 5900;
        var i = h.lastIndexOf(":");
        if (i > 0 && h.indexOf("]") < i) { port = parseInt(h.substring(i + 1)) || 5900; h = h.substring(0, i); }
        win.error = "";
        Qt.inputMethod.hide();
        view.connectTo(h, port, code.value);
    }

    // ---------------------------------------------------------- barra sullo schermo del PC
    Rectangle {
        visible: view.active
        anchors { horizontalCenter: parent.horizontalCenter; bottom: parent.bottom; bottomMargin: 2 * u }
        width: bar.width + 2.4 * u; height: 7 * u; radius: height / 2
        color: "#cc140a1a"; border.color: "#88cc4df0"
        opacity: barArea.containsPress || keys.activeFocus ? 1 : 0.55
        Row {
            id: bar
            anchors.centerIn: parent
            spacing: 1.2 * u
            Repeater {
                model: [["⌨", "keys"], ["✕", "close"]]
                delegate: Rectangle {
                    width: 5.4 * u; height: width; radius: width / 2
                    color: "#26f3e6f7"
                    Text { anchors.centerIn: parent; text: modelData[0]; color: win.text; font.pixelSize: 2.6 * u }
                    MouseArea {
                        anchors.fill: parent
                        onClicked: {
                            if (modelData[1] === "close") view.disconnectFromHost();
                            else { keys.forceActiveFocus(); Qt.inputMethod.show(); }
                        }
                    }
                }
            }
        }
        MouseArea { id: barArea; anchors.fill: parent; z: -1 }
    }

    // tastiera su schermo: quello che si scrive va al PC, lettera per lettera
    TextInput {
        id: keys
        x: -1000; width: 10; height: 10
        inputMethodHints: Qt.ImhNoPredictiveText | Qt.ImhNoAutoUppercase
        onTextChanged: if (text.length > 0) { view.sendText(text); text = ""; }
        Keys.onPressed: {
            var map = {}; map[Qt.Key_Backspace] = 0xff08; map[Qt.Key_Return] = 0xff0d; map[Qt.Key_Enter] = 0xff0d;
            map[Qt.Key_Tab] = 0xff09; map[Qt.Key_Escape] = 0xff1b; map[Qt.Key_Left] = 0xff51; map[Qt.Key_Up] = 0xff52;
            map[Qt.Key_Right] = 0xff53; map[Qt.Key_Down] = 0xff54; map[Qt.Key_Delete] = 0xffff;
            if (map[event.key] !== undefined) { view.sendKeysym(map[event.key]); event.accepted = true; }
        }
    }

    component Field: Rectangle {
        property alias placeholder: ph.text
        property alias value: input.text
        property alias hints: input.inputMethodHints
        signal accepted()
        function forceActiveFocus() { input.forceActiveFocus() }
        height: 7 * u; radius: height / 2
        color: win.card
        border.color: input.activeFocus ? win.accent : "#33f3e6f7"
        TextInput {
            id: input
            anchors { fill: parent; leftMargin: 3 * u; rightMargin: 3 * u }
            verticalAlignment: TextInput.AlignVCenter
            color: win.text; font.pixelSize: 2.3 * u
            selectByMouse: true
            onAccepted: parent.accepted()
        }
        Text { id: ph; anchors { left: parent.left; leftMargin: 3 * u; verticalCenter: parent.verticalCenter }
               visible: input.text.length === 0; color: "#6f5a78"; font.pixelSize: 2.3 * u }
    }
}
