#ifndef SD_LOGGER_H
#define SD_LOGGER_H

#include <Arduino.h>
#include <ESP8266WebServer.h>

class SdLogger {
public:
    bool begin(uint32_t bootCount);
    bool isAvailable() const { return sdReady_; }
    bool hasWriteError() const { return writeError_; }

    bool appendEvent(
        const char* category,
        const char* operation,
        const String& values,
        const String& result,
        const char* status,
        const char* errorCode = nullptr
    );

    void streamLogsJson(ESP8266WebServer& server, int maxRecords = 40);

private:
    bool sdReady_ = false;
    bool writeError_ = false;
    uint32_t bootCount_ = 1;
    uint32_t seq_ = 0;

    void rotateIfNeeded();
};

#endif // SD_LOGGER_H
