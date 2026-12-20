#ifndef WIFI_MANAGER_ESP_H
#define WIFI_MANAGER_ESP_H

#include <Arduino.h>
#include "DeviceModels.h"

class SdLogger;

class WifiManagerEsp {
public:
    void begin(const WifiRouterConfig& routerCfg, SdLogger& logger);
    void loop(const WifiRouterConfig& routerCfg, SdLogger& logger);
    void applyRouterCredentials(const WifiRouterConfig& routerCfg, SdLogger& logger);

    bool isRouterConnected() const;
    String activeIpAddress() const;
    String wifiModeString() const;
    int rssiDbm() const;
    bool hasRssi() const;

private:
    bool staConfigured_ = false;
    bool lastStaConnected_ = false;
    unsigned long lastReconnectAttemptMs_ = 0;
};

#endif // WIFI_MANAGER_ESP_H
