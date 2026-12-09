// Horizon Kinect per Linux (Horizon OS Tablet): il tablet come secondo schermo del PC con Horizon OS.
#include <QGuiApplication>
#include <QQmlApplicationEngine>
#include <QQmlContext>

#include "discovery.h"
#include "vncview.h"

int main(int argc, char **argv) {
    QCoreApplication::setApplicationName("horizon-kinect");
    QCoreApplication::setOrganizationName("Horizon");
    QCoreApplication::setApplicationVersion(HZK_VERSION);
    QGuiApplication app(argc, argv);
    qmlRegisterType<VncView>("Horizon.Kinect", 1, 0, "VncView");
    qmlRegisterType<Discovery>("Horizon.Kinect", 1, 0, "Discovery");
    QQmlApplicationEngine engine;
    engine.rootContext()->setContextProperty("appVersion", QStringLiteral(HZK_VERSION));
    // HORIZON_KINECT_QML: un'altra QML al posto dell'interfaccia (solo per le prove, test/selftest.qml)
    const QString alt = qEnvironmentVariable("HORIZON_KINECT_QML");
    engine.load(alt.isEmpty() ? QUrl(QStringLiteral("qrc:/Main.qml")) : QUrl::fromLocalFile(alt));
    if (engine.rootObjects().isEmpty()) return 1;
    return app.exec();
}
