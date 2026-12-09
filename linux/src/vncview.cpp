#include "vncview.h"

#include <QMutexLocker>
#include <QPainter>
#include <QTouchEvent>
#include <rfb/rfbclient.h>

static const int kTagWorker = 0x485a4b31;   // "HZK1": puntatore al VncWorker nel client di libvncclient

// ------------------------------------------------------------------ thread VNC

char *VncWorker::getPassword(rfbClient *cl) {
    auto *w = static_cast<VncWorker *>(rfbClientGetClientData(cl, (void *)&kTagWorker));
    return strdup(w->password_.toUtf8().constData());
}

rfbBool VncWorker::mallocFb(rfbClient *cl) {
    auto *w = static_cast<VncWorker *>(rfbClientGetClientData(cl, (void *)&kTagWorker));
    QMutexLocker l(&w->mx_);
    free(cl->frameBuffer);
    cl->frameBuffer = static_cast<uint8_t *>(calloc(size_t(cl->width) * cl->height, 4));
    w->w_ = cl->width;
    w->h_ = cl->height;
    return cl->frameBuffer ? TRUE : FALSE;
}

void VncWorker::gotUpdate(rfbClient *cl, int, int, int, int) {
    auto *w = static_cast<VncWorker *>(rfbClientGetClientData(cl, (void *)&kTagWorker));
    emit w->updated();
}

QImage VncWorker::frame() {
    QMutexLocker l(&mx_);
    if (!cl_ || !cl_->frameBuffer) return QImage();
    // pixel 32 bit little-endian 0x00RRGGBB = QImage::Format_RGB32
    return QImage(cl_->frameBuffer, cl_->width, cl_->height, cl_->width * 4, QImage::Format_RGB32).copy();
}

void VncWorker::pointer(int x, int y, int buttons) {
    QMutexLocker l(&mx_);
    queue_.append({0, x, y, buttons});
}

void VncWorker::key(quint32 keysym, bool down) {
    QMutexLocker l(&mx_);
    queue_.append({1, int(keysym), down ? 1 : 0, 0});
}

void VncWorker::run() {
    rfbClient *cl = rfbGetClient(8, 3, 4);
    cl->format.redShift = 16; cl->format.greenShift = 8; cl->format.blueShift = 0;
    cl->format.redMax = 255; cl->format.greenMax = 255; cl->format.blueMax = 255;
    rfbClientSetClientData(cl, (void *)&kTagWorker, this);
    cl->GetPassword = getPassword;
    cl->MallocFrameBuffer = mallocFb;
    cl->GotFrameBufferUpdate = gotUpdate;
    cl->canHandleNewFBSize = TRUE;
    static const QByteArray enc = qEnvironmentVariableIsSet("HORIZON_KINECT_ENCODINGS")   // solo per le prove
        ? qgetenv("HORIZON_KINECT_ENCODINGS") : QByteArray("tight zrle zlib copyrect hextile raw");
    cl->appData.encodingsString = enc.constData();
    cl->appData.compressLevel = 1;
    cl->appData.qualityLevel = quality;
    cl->appData.enableJPEG = TRUE;
    cl->serverHost = strdup(host_.toUtf8().constData());
    cl->serverPort = port_;
    if (!rfbInitClient(cl, nullptr, nullptr)) {   // libera cl da solo se fallisce
        emit failed("Collegamento non riuscito: controlla indirizzo e codice");
        return;
    }
    { QMutexLocker l(&mx_); cl_ = cl; }
    emit connected(cl->width, cl->height);
    while (!stop_) {
        QList<Ev> evs;
        { QMutexLocker l(&mx_); evs.swap(queue_); }
        for (const Ev &e : evs) {
            if (e.kind == 0) SendPointerEvent(cl, e.a, e.b, e.c);
            else SendKeyEvent(cl, uint32_t(e.a), e.b ? TRUE : FALSE);
        }
        int n = WaitForMessage(cl, 8000);          // 8 ms: anche i tocchi partono subito
        if (n < 0) break;
        if (n > 0 && !HandleRFBServerMessage(cl)) break;
    }
    { QMutexLocker l(&mx_); cl_ = nullptr; }
    rfbClientCleanup(cl);
    emit closed();
}

// ------------------------------------------------------------------ elemento QML

VncView::VncView(QQuickItem *parent) : QQuickPaintedItem(parent) {
    setAcceptedMouseButtons(Qt::LeftButton | Qt::RightButton);
    setAcceptTouchEvents(true);
    setFillColor(QColor("#0d0612"));
    setRenderTarget(QQuickPaintedItem::FramebufferObject);
    longPress_.setSingleShot(true);
    longPress_.setInterval(550);
    connect(&longPress_, &QTimer::timeout, this, [this] {
        if (moved_ || twoFinger_) return;
        longDone_ = true;                          // tocco lungo = clic destro dove è il dito
        send(start_, 4);
        send(start_, 0);
    });
}

VncView::~VncView() { disconnectFromHost(); }

void VncView::connectTo(const QString &host, int port, const QString &code) {
    disconnectFromHost();
    setStatus("Collegamento a " + host + "…");
    worker_ = new VncWorker(host, port > 0 ? port : 5900, code.trimmed());
    connect(worker_, &VncWorker::connected, this, [this](int w, int h) {
        ready_ = true;
        setStatus(QString("Collegato · %1 × %2").arg(w).arg(h));
    });
    connect(worker_, &VncWorker::updated, this, [this] {
        img_ = worker_ ? worker_->frame() : QImage();
        update();
    }, Qt::QueuedConnection);
    connect(worker_, &VncWorker::failed, this, [this](QString why) {
        setStatus(why);
        emit ended(why);
    });
    connect(worker_, &VncWorker::closed, this, [this] {
        ready_ = false;
        setStatus("Scollegato");
        emit ended("Il PC ha chiuso il collegamento");
    });
    worker_->start();
}

void VncView::disconnectFromHost() {
    if (!worker_) return;
    worker_->disconnect(this);
    worker_->stop();
    worker_->wait(3000);
    delete worker_;
    worker_ = nullptr;
    ready_ = false;
    img_ = QImage();
    setStatus("Non collegato");
    update();
}

QRectF VncView::target() const {
    if (img_.isNull()) return QRectF();
    QSizeF s = QSizeF(img_.size()).scaled(size(), Qt::KeepAspectRatio);
    return QRectF((width() - s.width()) / 2, (height() - s.height()) / 2, s.width(), s.height());
}

void VncView::paint(QPainter *p) {
    if (img_.isNull()) return;
    p->setRenderHint(QPainter::SmoothPixmapTransform, true);
    p->drawImage(target(), img_);
}

QPoint VncView::toRemote(QPointF pt) const {
    QRectF t = target();
    if (t.isEmpty()) return QPoint();
    qreal x = (pt.x() - t.x()) / t.width() * img_.width();
    qreal y = (pt.y() - t.y()) / t.height() * img_.height();
    return QPoint(qBound(0, int(x), img_.width() - 1), qBound(0, int(y), img_.height() - 1));
}

void VncView::send(QPointF p, int buttons) {
    if (!worker_ || !ready_) return;
    QPoint r = toRemote(p);
    worker_->pointer(r.x(), r.y(), buttons);
}

// ---- touch ----
void VncView::touchEvent(QTouchEvent *e) {
    const auto pts = e->touchPoints();
    if (pts.isEmpty()) return;
    if (pts.size() >= 2) {                         // due dita: rotellina (su/giù)
        if (!twoFinger_) { twoFinger_ = true; longPress_.stop(); if (dragging_) { send(last_, 0); dragging_ = false; } scrollAcc_ = 0; last_ = pts[0].pos(); }
        qreal dy = pts[0].pos().y() - last_.y();
        last_ = pts[0].pos();
        scrollAcc_ += dy;
        while (qAbs(scrollAcc_) > 24) {
            int b = scrollAcc_ > 0 ? 8 : 16;           // dito in giù = contenuto in su (rotellina su)
            send(pts[0].pos(), b);
            send(pts[0].pos(), 0);
            scrollAcc_ += scrollAcc_ > 0 ? -24 : 24;
        }
        if (e->type() == QEvent::TouchEnd) twoFinger_ = false;
        e->accept();
        return;
    }
    const QTouchEvent::TouchPoint &tp = pts[0];
    switch (e->type()) {
    case QEvent::TouchBegin:
        start_ = last_ = tp.pos();
        moved_ = dragging_ = longDone_ = twoFinger_ = false;
        longPress_.start();
        send(start_, 0);                           // sposta il puntatore lì
        break;
    case QEvent::TouchUpdate:
        if (twoFinger_) break;
        if (!moved_ && (tp.pos() - start_).manhattanLength() > 18) {
            moved_ = true;
            longPress_.stop();
            if (!longDone_) { dragging_ = true; send(start_, 1); }   // premi dove è iniziato il trascinamento
        }
        last_ = tp.pos();
        if (dragging_) send(last_, 1);
        break;
    case QEvent::TouchEnd:
    case QEvent::TouchCancel:
        longPress_.stop();
        if (twoFinger_) { twoFinger_ = false; break; }
        if (dragging_) { send(last_, 0); dragging_ = false; }
        else if (!moved_ && !longDone_) { send(start_, 1); send(start_, 0); }   // tocco = clic
        break;
    default: break;
    }
    e->accept();
}

// ---- mouse (QEMU, tastiera e mouse collegati al tablet) ----
static int mask(Qt::MouseButtons b) {
    return (b & Qt::LeftButton ? 1 : 0) | (b & Qt::MiddleButton ? 2 : 0) | (b & Qt::RightButton ? 4 : 0);
}
void VncView::mousePressEvent(QMouseEvent *e) { send(e->localPos(), mask(e->buttons())); e->accept(); }
void VncView::mouseMoveEvent(QMouseEvent *e) { send(e->localPos(), mask(e->buttons())); e->accept(); }
void VncView::mouseReleaseEvent(QMouseEvent *e) { send(e->localPos(), mask(e->buttons())); e->accept(); }
void VncView::wheelEvent(QWheelEvent *e) {
    int b = e->angleDelta().y() > 0 ? 8 : 16;
    send(e->position(), b);
    send(e->position(), 0);
    e->accept();
}

// ---- tastiera su schermo ----
void VncView::sendText(const QString &text) {
    if (!worker_ || !ready_) return;
    for (const QChar c : text) {
        uint u = c.unicode();
        quint32 ks = u < 0x100 ? u : (0x01000000 | u);   // keysym Unicode (X11)
        if (u == '\n') ks = 0xff0d;
        worker_->key(ks, true);
        worker_->key(ks, false);
    }
}

void VncView::sendKeysym(quint32 keysym) {
    if (!worker_ || !ready_) return;
    worker_->key(keysym, true);
    worker_->key(keysym, false);
}

bool VncView::saveFrame(const QString &path) {
    const QImage f = worker_ ? worker_->frame() : QImage();
    return !f.isNull() && f.save(path);
}
