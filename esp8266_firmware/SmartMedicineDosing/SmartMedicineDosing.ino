#include <Arduino.h>
#include "ConfigPinMap.h"
#include "StorageManager.h"
#include "SdLogger.h"
#include "DosingController.h"
#include "WifiManagerEsp.h"
#include "WebApiServer.h"

StorageManager   gStorage;
SdLogger         gLogger;
DosingController gController;
WifiManagerEsp   gWifi;
WebApiServer     gWebApi(gController, gStorage, gLogger, gWifi);

void setup() {
    Serial.begin(115200);
    delay(200);
    Serial.println();
    Serial.println(F("=========================================="));
    Serial.println(F(" Smart Medicine Dosing System — ESP8266"));
    Serial.print(F(" Firmware Version: "));
    Serial.println(F(FIRMWARE_VERSION));
    Serial.println(F("=========================================="));

    gStorage.begin();
    uint32_t bootCount = 1;
    gController.begin(gStorage, gLogger, bootCount);
    gWifi.begin(gController.wifiConfig(), gLogger);
    gWebApi.begin();
}

void loop() {
    gWifi.loop(gController.wifiConfig(), gLogger);
    gController.loop(gStorage, gLogger);
    gWebApi.handleClient();
    yield();
}
