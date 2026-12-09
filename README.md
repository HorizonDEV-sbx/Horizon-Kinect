# Horizon Kinect

Usa lo schermo di un **telefono o tablet Android** (5.0 o successivo), di un **iPhone o iPad**
(iOS 16 o successivo), di un **Mac** o di un **PC Windows** come **secondo schermo del PC** con [Horizon OS](https://github.com/HorizonDEV-sbx/Horizon-OS).

![Il secondo schermo del PC su un tablet](docs/kinect-tablet.jpg)

| Telefono | PC (app Horizon Kinect) |
|---|---|
| ![Horizon Kinect su un telefono](docs/kinect-telefono.jpg) | ![Horizon Kinect sul PC](docs/kinect-pc.jpg) |

> **0.2.8, molto più veloce**: fino a 60 immagini al secondo e qualità che si adatta al Wi-Fi. Per avere tutta la
> velocità serve anche Horizon OS 0.3.3 sul PC.

## Installazione

Scarica `HorizonKinect-VERSIONE.apk` dalle [release](https://github.com/HorizonDEV-sbx/Horizon-Kinect/releases) (la più recente che contiene l'APK),
aprilo sul telefono e consenti l'installazione da quella app. Su Horizon OS Tablet è già installata.

### Aggiornamenti

Dalla 0.2.3 l'app si aggiorna da sola: all'apertura (al massimo ogni 6 ore) controlla le release di
questa repo e, se c'è una versione nuova, nella sezione **Aggiornamenti** compare
**Scarica e installa**. L'app scarica l'APK, ne controlla dimensione e SHA-256 e lo passa ad Android,
che chiede conferma (la prima volta anche il permesso di installare app da Horizon Kinect).
Android accetta l'aggiornamento solo se è firmato con la stessa chiave. **Cerca aggiornamenti**
controlla subito. Per pubblicare una versione basta una release con l'asset `HorizonKinect-VERSIONE.apk`.

## Mac e Windows

Dalle [release](https://github.com/HorizonDEV-sbx/Horizon-Kinect/releases) scarica:

- **Mac** (macOS 11 o successivo, Apple Silicon e Intel): `HorizonKinect-VERSIONE-mac.dmg` (aprilo e
  trascina **Horizon Kinect** in Applicazioni) oppure `HorizonKinect-VERSIONE-mac-app.zip` (la sola
  `Horizon Kinect.app`: estraila e spostala in Applicazioni). L'app non è autenticata da Apple: la prima volta macOS la
  blocca. Apri **Impostazioni di Sistema → Privacy e sicurezza** e premi **Apri comunque**. Quando
  macOS chiede di trovare dispositivi nella rete locale, consenti.
- **Windows 10/11** (64 bit): `HorizonKinect-VERSIONE-windows-setup.exe` installa Horizon Kinect (senza
  permessi di amministratore) con i collegamenti nel menu Start e sul desktop; si disinstalla da
  **Impostazioni → App**. In alternativa `HorizonKinect-VERSIONE-windows-x64.zip`: estrai la cartella e apri
  **Horizon Kinect.exe**, senza installare. Se compare "Windows ha protetto il PC", premi **Ulteriori informazioni →
  Esegui comunque**. Se il Firewall chiede il permesso, consenti le reti private.

Java è già incluso, non serve installare altro. Mouse e tastiera del Mac o del PC Windows comandano lo
schermo virtuale; **F11** passa a schermo intero e chiudere la finestra scollega. L'app controlla da sola
le nuove versioni e apre la pagina per scaricarle.

![Horizon Kinect su Mac](docs/kinect-mac.jpg)

![La finestra del dmg](docs/kinect-mac-dmg.jpg)

## iPhone e iPad

Apple permette di installare app fuori dall'App Store solo se sono firmate con un Apple ID. Per questo
`HorizonKinect-VERSIONE-ios.ipa` (nelle [release](https://github.com/HorizonDEV-sbx/Horizon-Kinect/releases)
o creato con `ios/build.sh`) **non è firmato**: lo firma per te AltStore o Sideloadly con il **tuo**
Apple ID (va bene quello gratuito). Ti servono un Mac o un PC Windows, il cavo USB e iOS/iPadOS 16 o successivo.

**Con Sideloadly** ([sideloadly.io](https://sideloadly.io), Mac e Windows):

1. Installa Sideloadly (su Windows anche iTunes e iCloud scaricati dal sito di Apple, non dal Microsoft Store).
2. Collega l'iPhone o l'iPad con il cavo, sbloccalo e tocca **Autorizza** se chiede di fidarsi del computer.
3. Trascina il file `.ipa` nella finestra di Sideloadly, scrivi il tuo Apple ID e premi **Start**. La password
   e l'eventuale codice di verifica li chiede Sideloadly: scrivili tu (vanno solo ad Apple).
4. Sull'iPhone/iPad apri **Impostazioni → Generali → VPN e gestione dispositivi**, tocca il tuo Apple ID
   e poi **Autorizza**.
5. La prima volta iOS chiede anche la **Modalità sviluppatore**: **Impostazioni → Privacy e sicurezza →
   Modalità sviluppatore**, attivala e riavvia.

**Con AltStore** ([altstore.io](https://altstore.io), Mac e Windows): installa AltServer sul computer e
da lì AltStore sul dispositivo (seguendo la guida del sito), autorizza il profilo come al punto 4 e attiva la
Modalità sviluppatore come al punto 5. Poi aggiungi la sorgente di Horizon OS: in AltStore apri
**Sources → +** e incolla

```
https://raw.githubusercontent.com/HorizonDEV-sbx/Horizon-Kinect/main/ios/altstore-source.json
```

Nella sorgente compare **Horizon Kinect**: tocca **Free** (o **Get**) per installarlo. Da lì AltStore
mostra anche gli aggiornamenti (**My Apps → Update**). Funziona allo stesso modo con SideStore. In
alternativa puoi aprire il file `.ipa` scaricato con **My Apps → +**.

Cose da sapere:

- Con un Apple ID gratuito l'app **scade dopo 7 giorni**: per rinnovarla rifai l'installazione con
  Sideloadly, oppure lascia fare ad AltStore, che la rinnova da solo quando il computer con AltServer è
  acceso nella stessa rete Wi-Fi. Con un Apple ID gratuito puoi avere al massimo 3 app installate così.
- Al primo avvio iOS chiede di **trovare dispositivi nella rete locale**: tocca **Consenti**, altrimenti
  i PC non compaiono (si cambia in **Impostazioni → Privacy e sicurezza → Rete locale**).
- **Aggiornamenti**: l'app controlla le release (al massimo ogni 6 ore, o subito con **Cerca
  aggiornamenti**) e, se c'è un `HorizonKinect-VERSIONE-ios.ipa` più nuovo, apre la pagina per scaricarlo.
  Installalo come il primo, con lo stesso Apple ID: l'app si aggiorna al posto della vecchia.
- Sull'iPad funzionano anche mouse, trackpad e tastiera collegati; su iPhone e iPad la tastiera Bluetooth
  manda i tasti al PC (frecce, Invio, Esc, Tab e gli altri tasti speciali compresi).

## Horizon OS Tablet (Linux)

In **Horizon OS Tablet** (Ubuntu Touch) Horizon Kinect è già installato: è un'app Linux nativa
(`linux/`, Qt 5 + libvncclient) con la stessa ricerca dei PC in rete e lo stesso codice di 8 cifre.
Tocca = clic, tocco lungo = clic destro, trascina = sposta, due dita = scorri; ⌨ apre la tastiera.

Prova automatica in Docker, con un PC finto (Xvfb + x11vnc + `desktop/test/fake-pc.py`): l'app trova il PC,
entra con il codice e l'immagine ricevuta viene confrontata con lo schermo vero.

```bash
bash linux/test/kinect-linux-test.sh
```

## Uso

1. Sul PC (Horizon OS 0.2.7 o successivo) apri **Horizon Kinect**, scegli la risoluzione e premi **Avvia**:
   compare un codice di 8 cifre.
2. Sul telefono (o sull'iPhone, iPad, Mac, PC Windows) apri **Horizon Kinect**: il PC compare da solo sulla stessa rete Wi-Fi (altrimenti
   scrivi l'indirizzo mostrato sul PC). Scrivi il codice e tocca **Collegati**.

| Gesto | Effetto sul PC |
|---|---|
| Tocca | clic |
| Tieni premuto | clic destro |
| Trascina | trascina |
| Due dita su e giù | scorre |
| Pizzica | zoom sul telefono |
| ⌨ | tastiera |
| Indietro o ✕ | scollega |

## Come funziona

Il PC crea uno schermo virtuale di Plasma con `krfb-virtualmonitor` (KDE) e lo trasmette con il
protocollo VNC (RFB 3.8). L'app è un client VNC scritto da zero, senza librerie esterne:
autenticazione VNC (DES, `src/.../Des.java`), codifiche ZRLE, CopyRect e Raw (`Rfb.java`).
I PC si annunciano sulla porta UDP 47800; il telefono chiede `HZK?` in broadcast. L'app per iPhone e
iPad (`ios/`, Swift, stesso protocollo riscritto in `Rfb.swift` e `Des.swift`) non può mandare broadcast
senza un permesso speciale di Apple, quindi chiede `HZK?` a ogni indirizzo della rete locale (`Discovery.swift`).

La connessione non è cifrata: usala nella tua rete di casa. Il codice cambia a ogni avvio e lo
schermo virtuale si spegne dopo 10 minuti senza dispositivi collegati.

## Build

```bash
./build.sh
```

Serve Docker. Il risultato è `build/HorizonKinect-VERSIONE.apk`, firmato con `keys/horizon-tablet.jks`
(esclusa da git: tienine una copia, gli aggiornamenti devono avere la stessa firma).

Mac e Windows (in `desktop/`, Java Swing con lo stesso `Rfb.java` dell'app Android), da un Mac Apple
Silicon con il JDK Temurin 21 e Docker:

```bash
desktop/build.sh
```

Crea in `desktop/build/` il dmg e lo zip della `.app` per Mac (con i runtime Java per Apple Silicon e
Intel), l'installer `-windows-setup.exe` (NSIS) e lo zip `-windows-x64.zip` (con `Horizon Kinect.exe`,
compilato con MinGW). I runtime vengono
ridotti con `jlink` dai JDK Temurin, scaricati una volta e controllati con lo SHA-256. La versione è
`VERSION` in `desktop/src/org/horizon/kinect/DesktopApp.java`. La finestra del dmg (sfondo disegnato da
`desktop/mac/DmgBackground.java`, icone e dimensioni in `desktop/mac/dmg-settings.py`) è scritta con
[dmgbuild](https://github.com/dmgbuild/dmgbuild), installato da solo in `desktop/cache/venv`. Prova da capo a capo:
`desktop/test/fake-pc.py` (un PC finto nella rete) e `DesktopTest.java`, con il server VNC di prova.

iPhone e iPad, da un Mac con Xcode 16 o successivo (`xcode-select` deve puntare a `Xcode.app`):

```bash
ios/build.sh
```

Crea `ios/build/HorizonKinect-VERSIONE-ios.ipa` (con lo `.sha256`) senza firma: non servono account né
certificati, la firma la aggiunge AltStore o Sideloadly. La versione è `MARKETING_VERSION` in
`ios/HorizonKinect.xcodeproj/project.pbxproj`. Lo script aggiorna anche la sorgente AltStore
`ios/altstore-source.json` (con `ios/altstore-source.py`: versione, dimensione e SHA-256 dell'.ipa appena
creato). Per pubblicare: commit della sorgente e release `vVERSIONE` con **quello stesso** `.ipa`
(ogni build ha uno SHA-256 diverso, e AltStore rifiuta un file che non corrisponde). Per provarla nel simulatore apri il progetto con Xcode e
premi ▶; `desktop/test/fake-pc.py` e il server VNC di prova vanno bene anche qui.

## Licenza

[GPL-3.0](LICENSE). Fa parte del progetto Horizon OS.
