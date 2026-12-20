#ifndef WEB_API_SERVER_H
#define WEB_API_SERVER_H

#include <Arduino.h>
#include <ESP8266WebServer.h>
#include "DosingController.h"
#include "StorageManager.h"
#include "SdLogger.h"
#include "WifiManagerEsp.h"

class WebApiServer {
public:
    WebApiServer(
        DosingController& controller,
        StorageManager& storage,
        SdLogger& logger,
        WifiManagerEsp& wifi
    );

    void begin();
    void handleClient();

private:
    ESP8266WebServer server_;
    DosingController& ctrl_;
    StorageManager& storage_;
    SdLogger& logger_;
    WifiManagerEsp& wifi_;

    bool ensureAuthenticated();
    void sendJsonError(int httpCode, const String& errorCode, const String& message);
    String buildMedicineJson() const;
    String buildTankJson() const;
    String buildPumpTestJson(const String& message) const;
    String buildAutoJson(const String& message) const;

    void handleGetStatus();
    void handleMeasure();
    void handleReference();
    void handleGetTank();
    void handlePostTank();
    void handleGetMedicine();
    void handlePostMedicine();
    void handleGetRefill();
    void handlePostRefill();
    void handleGetPumpTest();
    void handlePostPumpTest();
    void handleGetAuto();
    void handlePostAuto();
    void handleGetLogs();
    void handlePostWifi();
    void handlePostCycleReset();
    void handleNotFound();
};

#endif // WEB_API_SERVER_H
