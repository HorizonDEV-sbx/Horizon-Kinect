#include "discovery.h"

#include <QJsonDocument>
#include <QJsonObject>
#include <QNetworkDatagram>
#include <QNetworkInterface>

static const quint16 kPort = 47800;

Discovery::Discovery(QObject *parent) : QObject(parent) {
    timer_.setInterval(2000);
    connect(&timer_, &QTimer::timeout, this, &Discovery::ask);
    connect(&sock_, &QUdpSocket::readyRead, this, &Discovery::read);
}

void Discovery::start() {
    if (sock_.state() != QAbstractSocket::BoundState)
        sock_.bind(QHostAddress::AnyIPv4, kPort, QUdpSocket::ShareAddress | QUdpSocket::ReuseAddressHint);
    timer_.start();
    ask();
    emit searchingChanged();
}

void Discovery::stop() {
    timer_.stop();
    sock_.close();
    emit searchingChanged();
}

void Discovery::ask() {
    const QByteArray q = "HZK?";
    sock_.writeDatagram(q, QHostAddress::Broadcast, kPort);
    // anche sul broadcast di ogni rete (alcuni router non inoltrano 255.255.255.255)
    for (const QNetworkInterface &i : QNetworkInterface::allInterfaces()) {
        if (!(i.flags() & QNetworkInterface::IsUp) || (i.flags() & QNetworkInterface::IsLoopBack)) continue;
        for (const QNetworkAddressEntry &a : i.addressEntries())
            if (!a.broadcast().isNull()) sock_.writeDatagram(q, a.broadcast(), kPort);
    }
}

void Discovery::read() {
    bool changed = false;
    while (sock_.hasPendingDatagrams()) {
        QNetworkDatagram d = sock_.receiveDatagram(2048);
        const QByteArray data = d.data();
        if (!data.startsWith('{')) continue;
        QJsonObject o = QJsonDocument::fromJson(data).object();
        if (o.value("app").toString() != "horizon-kinect") continue;
        QString addr = d.senderAddress().toString();
        if (addr.startsWith("::ffff:")) addr = addr.mid(7);
        QVariantMap pc;
        pc["addr"] = addr;
        pc["name"] = o.value("name").toString(addr);
        pc["port"] = o.value("port").toInt(5900);
        pc["w"] = o.value("w").toInt();
        pc["h"] = o.value("h").toInt();
        bool known = false;
        for (int k = 0; k < pcs_.size(); ++k)
            if (pcs_[k].toMap().value("addr") == addr) { known = true; if (pcs_[k] != QVariant(pc)) { pcs_[k] = pc; changed = true; } }
        if (!known) { pcs_.append(pc); changed = true; }
    }
    if (changed) emit pcsChanged();
}
