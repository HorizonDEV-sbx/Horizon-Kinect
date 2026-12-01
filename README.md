# Horizon Kinect

Usa lo schermo di un **telefono o tablet Android** (5.0 o successivo) come **secondo schermo del PC**
con [Horizon OS](https://github.com/HorizonDEV-sbx/Horizon-OS).

![Il secondo schermo del PC su un tablet](docs/kinect-tablet.jpg)

| Telefono | PC (app Horizon Kinect) |
|---|---|
| ![Horizon Kinect su un telefono](docs/kinect-telefono.jpg) | ![Horizon Kinect sul PC](docs/kinect-pc.jpg) |

## Installazione

Scarica `HorizonKinect-VERSIONE.apk` dalle [release](https://github.com/HorizonDEV-sbx/Horizon-Kinect/releases/latest),
aprilo sul telefono e consenti l'installazione da quella app. Su Horizon OS Tablet è già installata e
si aggiorna da qui.

## Uso

1. Sul PC (Horizon OS 0.2.7 o successivo) apri **Horizon Kinect**, scegli la risoluzione e premi **Avvia**:
   compare un codice di 8 cifre.
2. Sul telefono apri **Horizon Kinect**: il PC compare da solo sulla stessa rete Wi-Fi (altrimenti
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

## Licenza

[GPL-3.0](LICENSE). Fa parte del progetto Horizon OS.
