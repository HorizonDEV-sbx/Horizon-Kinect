// Horizon Kinect per Linux — lo schermo virtuale del PC (krfb-virtualmonitor) dentro un elemento QML,
// comandato con il touch. Il protocollo VNC lo fa libvncclient (Tight con JPEG, autenticazione DES
// con il codice di 8 cifre mostrato dal PC) in un thread a parte.
#pragma once
#include <QImage>
#include <QMutex>
#include <QPointF>
#include <QQuickPaintedItem>
#include <QThread>
#include <QTimer>
#include <atomic>

struct _rfbClient;

class VncWorker : public QThread {
    Q_OBJECT
public:
    VncWorker(QString host, int port, QString password) : host_(host), port_(port), password_(password) {}
    void stop() { stop_ = true; }
    void pointer(int x, int y, int buttons);
    void key(quint32 keysym, bool down);
    QImage frame();             // copia dell'ultima immagine
    QSize size() const { return QSize(w_, h_); }
    int quality = 7;
signals:
    void connected(int w, int h);
    void updated();
    void failed(QString why);
    void closed();
protected:
    void run() override;
private:
    static char *getPassword(_rfbClient *cl);
    static signed char mallocFb(_rfbClient *cl);
    static void gotUpdate(_rfbClient *cl, int x, int y, int w, int h);
    QString host_; int port_; QString password_;
    std::atomic<bool> stop_{false};
    _rfbClient *cl_ = nullptr;
    QMutex mx_;
    std::atomic<int> w_{0}, h_{0};
    struct Ev { int kind, a, b, c; };   // 0 = puntatore (x, y, tasti), 1 = tasto (keysym, giù)
    QList<Ev> queue_;
};

class VncView : public QQuickPaintedItem {
    Q_OBJECT
    Q_PROPERTY(QString status READ status NOTIFY statusChanged)
    Q_PROPERTY(bool active READ active NOTIFY statusChanged)
    Q_PROPERTY(QSize remoteSize READ remoteSize NOTIFY statusChanged)
public:
    explicit VncView(QQuickItem *parent = nullptr);
    ~VncView() override;
    Q_INVOKABLE void connectTo(const QString &host, int port, const QString &code);
    Q_INVOKABLE void disconnectFromHost();
    Q_INVOKABLE void sendText(const QString &text);
    Q_INVOKABLE void sendKeysym(quint32 keysym);
    Q_INVOKABLE bool saveFrame(const QString &path);   // per le prove: l'immagine ricevuta, com'è
    QString status() const { return status_; }
    bool active() const { return worker_ != nullptr && ready_; }
    QSize remoteSize() const { return worker_ ? worker_->size() : QSize(); }
    void paint(QPainter *p) override;
signals:
    void statusChanged();
    void ended(QString why);
protected:
    void touchEvent(QTouchEvent *e) override;
    void mousePressEvent(QMouseEvent *e) override;
    void mouseMoveEvent(QMouseEvent *e) override;
    void mouseReleaseEvent(QMouseEvent *e) override;
    void wheelEvent(QWheelEvent *e) override;
private:
    QRectF target() const;
    QPoint toRemote(QPointF p) const;
    void send(QPointF p, int buttons);
    void setStatus(const QString &s) { status_ = s; emit statusChanged(); }
    VncWorker *worker_ = nullptr;
    bool ready_ = false;
    QString status_ = "Non collegato";
    QImage img_;
    // gesti: tocco = clic, tocco lungo = clic destro, trascina = trascina, due dita = rotellina
    QTimer longPress_;
    QPointF start_, last_;
    bool moved_ = false, dragging_ = false, longDone_ = false, twoFinger_ = false;
    qreal scrollAcc_ = 0;
};
