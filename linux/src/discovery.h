// Horizon Kinect per Linux — trova i PC con Horizon Kinect attivo: chiede "HZK?" in broadcast sulla
// porta UDP 47800 ogni 2 secondi e raccoglie le risposte JSON {"app":"horizon-kinect","name","port","w","h"},
// come le app Android, iOS, Mac e Windows.
#pragma once
#include <QObject>
#include <QTimer>
#include <QUdpSocket>
#include <QVariantList>

class Discovery : public QObject {
    Q_OBJECT
    Q_PROPERTY(QVariantList pcs READ pcs NOTIFY pcsChanged)
    Q_PROPERTY(bool searching READ searching NOTIFY searchingChanged)
public:
    explicit Discovery(QObject *parent = nullptr);
    QVariantList pcs() const { return pcs_; }
    bool searching() const { return timer_.isActive(); }
    Q_INVOKABLE void start();
    Q_INVOKABLE void stop();
signals:
    void pcsChanged();
    void searchingChanged();
private:
    void ask();
    void read();
    QUdpSocket sock_;
    QTimer timer_;
    QVariantList pcs_;
};
