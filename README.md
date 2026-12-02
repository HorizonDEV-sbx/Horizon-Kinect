# Horizon Kinect

Usa lo schermo di un **telefono o tablet Android** (5.0 o successivo), di un **Mac** o di un
**PC Windows** come **secondo schermo del PC** con [Horizon OS](https://github.com/HorizonDEV-sbx/Horizon-OS).

![Il secondo schermo del PC su un tablet](docs/kinect-tablet.jpg)

| Telefono | PC (app Horizon Kinect) |
|---|---|
| ![Horizon Kinect su un telefono](docs/kinect-telefono.jpg) | ![Horizon Kinect sul PC](docs/kinect-pc.jpg) |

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

## Uso

1. Sul PC (Horizon OS 0.2.7 o successivo) apri **Horizon Kinect**, scegli la risoluzione e premi **Avvia**:
   compare un codice di 8 cifre.
2. Sul telefono (o sul Mac / PC Windows) apri **Horizon Kinect**: il PC compare da solo sulla stessa rete Wi-Fi (altrimenti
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
I PC si annunciano sulla porta UDP 47800; il telefono chiede `HZK?` in broadcast.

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

## Licenza

[GPL-3.0](LICENSE). Fa parte del progetto Horizon OS.
