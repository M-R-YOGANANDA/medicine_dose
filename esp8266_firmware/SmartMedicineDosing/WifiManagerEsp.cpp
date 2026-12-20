#include "WifiManagerEsp.h"
#include "ConfigPinMap.h"
#include "SdLogger.h"
#include <ESP8266WiFi.h>

static const unsigned long STA_RETRY_INTERVAL_MS = 30000UL;

void WifiManagerEsp::begin(const WifiRouterConfig& routerCfg, SdLogger& logger) {
    WiFi.persistent(false);
    WiFi.mode(WIFI_AP_STA);

    IPAddress apIp(192, 168, 4, 1);
    IPAddress apGateway(192, 168, 4, 1);
    IPAddress apSubnet(255, 255, 255, 0);
    WiFi.softAPConfig(apIp, apGateway, apSubnet);
    bool apOk = WiFi.softAP(AP_DEFAULT_SSID, AP_DEFAULT_PASS);

    Serial.print(F("[WiFi] AP "));
    Serial.print(AP_DEFAULT_SSID);
    Serial.print(apOk ? F(" active at ") : F(" failed: "));
    Serial.println(WiFi.softAPIP());

    logger.appendEvent(
        "wifi",
        "Access Point Started",
        "SSID=" + String(AP_DEFAULT_SSID) + ", IP=" + WiFi.softAPIP().toString(),
        apOk ? "Hotspot ready" : "Hotspot start failed",
        apOk ? "ok" : "failed"
    );

    applyRouterCredentials(routerCfg, logger);
}

void WifiManagerEsp::applyRouterCredentials(const WifiRouterConfig& routerCfg, SdLogger& logger) {
    staConfigured_ = routerCfg.ssid.length() > 0;
    if (staConfigured_) {
        Serial.print(F("[WiFi] Connecting to 2.4GHz router: "));
        Serial.println(routerCfg.ssid);
        WiFi.begin(routerCfg.ssid.c_str(), routerCfg.password.c_str());
        lastReconnectAttemptMs_ = millis();
        lastStaConnected_ = false;
        logger.appendEvent(
            "wifi",
            "Router Connection Started",
            "SSID=" + routerCfg.ssid,
            "STA attempt started (AP remains active)",
            "ok"
        );
    } else {
        WiFi.disconnect(false);
        lastStaConnected_ = false;
        logger.appendEvent(
            "wifi",
            "Router Wi-Fi Cleared",
            "SSID=<none>",
            "Operating in hotspot-only mode",
            "ok"
        );
    }
}

void WifiManagerEsp::loop(const WifiRouterConfig& routerCfg, SdLogger& logger) {
    if (!staConfigured_) return;

    bool connected = (WiFi.status() == WL_CONNECTED);
    if (connected && !lastStaConnected_) {
        lastStaConnected_ = true;
        Serial.print(F("[WiFi] Router connected! Assigned IP: "));
        Serial.println(WiFi.localIP());
        logger.appendEvent(
            "wifi",
            "Router Wi-Fi Connected",
            "SSID=" + routerCfg.ssid + ", IP=" + WiFi.localIP().toString() + ", RSSI=" + String(WiFi.RSSI()) + " dBm",
            "STA link established",
            "ok"
        );
    } else if (!connected && lastStaConnected_) {
        lastStaConnected_ = false;
        Serial.println(F("[WiFi] Router disconnected; AP hotspot remains active."));
        logger.appendEvent(
            "wifi",
            "Router Wi-Fi Disconnected",
            "SSID=" + routerCfg.ssid + ", AP=" + WiFi.softAPIP().toString(),
            "Hotspot fallback maintained",
            "warning",
            "WIFI_DISCONNECTED"
        );
        lastReconnectAttemptMs_ = millis();
    } else if (!connected) {
        unsigned long now = millis();
        if ((now - lastReconnectAttemptMs_) >= STA_RETRY_INTERVAL_MS) {
            lastReconnectAttemptMs_ = now;
            Serial.println(F("[WiFi] Retrying router connection..."));
            WiFi.begin(routerCfg.ssid.c_str(), routerCfg.password.c_str());
        }
    }
}

bool WifiManagerEsp::isRouterConnected() const {
    return staConfigured_ && (WiFi.status() == WL_CONNECTED);
}

String WifiManagerEsp::activeIpAddress() const {
    if (isRouterConnected()) {
        return WiFi.localIP().toString();
    }
    return WiFi.softAPIP().toString();
}

String WifiManagerEsp::wifiModeString() const {
    if (isRouterConnected()) return "router";
    return "hotspot";
}

bool WifiManagerEsp::hasRssi() const {
    return isRouterConnected();
}

int WifiManagerEsp::rssiDbm() const {
    if (isRouterConnected()) return WiFi.RSSI();
    return 0;
}
