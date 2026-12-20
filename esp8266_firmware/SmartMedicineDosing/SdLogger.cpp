#include "SdLogger.h"
#include "ConfigPinMap.h"
#include "JsonHelper.h"
#include <SPI.h>
#include <SD.h>

static const char* SD_LOG_FILE      = "/dosing_logs.jsonl";
static const char* SD_LOG_PREV_FILE = "/dosing_logs_prev.jsonl";
static const uint32_t MAX_SD_LOG_BYTES = 524288UL; // 512 KB rotation cap

bool SdLogger::begin(uint32_t bootCount) {
    bootCount_ = bootCount;
    seq_ = 0;
    writeError_ = false;
    SPI.begin();
    sdReady_ = SD.begin(PIN_SD_CS);
    if (!sdReady_) {
        Serial.println(F("[SD] microSD card initialization failed or card missing."));
        return false;
    }
    Serial.println(F("[SD] microSD card mounted (FAT32)."));
    return true;
}

void SdLogger::rotateIfNeeded() {
    if (!sdReady_) return;
    File f = SD.open(SD_LOG_FILE, FILE_READ);
    if (!f) return;
    uint32_t sz = f.size();
    f.close();
    if (sz >= MAX_SD_LOG_BYTES) {
        if (SD.exists(SD_LOG_PREV_FILE)) {
            SD.remove(SD_LOG_PREV_FILE);
        }
        SD.rename(SD_LOG_FILE, SD_LOG_PREV_FILE);
    }
}

bool SdLogger::appendEvent(
    const char* category,
    const char* operation,
    const String& values,
    const String& result,
    const char* status,
    const char* errorCode
) {
    if (!sdReady_) {
        return false;
    }

    rotateIfNeeded();

    seq_++;
    unsigned long uptimeSec = millis() / 1000UL;
    String logId = "SD-" + String(bootCount_) + "-" + String(seq_);
    String valuesWithUptime = "uptime=" + String(uptimeSec) + "s";
    if (values.length() > 0) {
        valuesWithUptime += " | ";
        valuesWithUptime += values;
    }

    String line = "{";
    bool first = true;
    JsonBuild::addString(line, first, "id", logId);
    JsonBuild::addInt(line, first, "uptimeSec", (long)uptimeSec);
    JsonBuild::addString(line, first, "category", String(category));
    JsonBuild::addString(line, first, "operation", String(operation));
    JsonBuild::addString(line, first, "values", valuesWithUptime);
    JsonBuild::addString(line, first, "result", result);
    JsonBuild::addString(line, first, "status", String(status));
    JsonBuild::addStringOrNull(
        line,
        first,
        "errorCode",
        errorCode != nullptr ? String(errorCode) : String(""),
        errorCode != nullptr && strlen(errorCode) > 0
    );
    line += "}";

    File f = SD.open(SD_LOG_FILE, FILE_WRITE);
    if (!f) {
        writeError_ = true;
        // Re-check card presence without crashing
        sdReady_ = SD.begin(PIN_SD_CS);
        return false;
    }
    size_t written = f.println(line);
    f.flush();
    f.close();
    if (written == 0) {
        writeError_ = true;
        return false;
    }
    writeError_ = false;
    return true;
}

void SdLogger::streamLogsJson(ESP8266WebServer& server, int maxRecords) {
    if (!sdReady_) {
        sdReady_ = SD.begin(PIN_SD_CS);
    }
    if (!sdReady_) {
        server.send(503, "application/json",
                    "{\"errorCode\":\"SD_CARD_NOT_AVAILABLE\",\"error\":\"microSD card not available or missing.\"}");
        return;
    }

    if (!SD.exists(SD_LOG_FILE)) {
        server.send(200, "application/json",
                    "{\"logs\":[],\"sdCardAvailable\":true,\"timestampBasis\":\"uptime_seconds\"}");
        return;
    }

    File f = SD.open(SD_LOG_FILE, FILE_READ);
    if (!f) {
        server.send(503, "application/json",
                    "{\"errorCode\":\"SD_CARD_READ_FAILED\",\"error\":\"Failed to open log file on microSD card.\"}");
        return;
    }

    // Count total lines in first pass so we only stream the newest maxRecords without large heap buffers
    int totalLines = 0;
    while (f.available()) {
        String line = f.readStringUntil('\n');
        line.trim();
        if (line.length() > 2 && line[0] == '{') {
            totalLines++;
        }
        yield();
    }
    f.close();

    int skipLines = (totalLines > maxRecords) ? (totalLines - maxRecords) : 0;

    File fRead = SD.open(SD_LOG_FILE, FILE_READ);
    if (!fRead) {
        server.send(503, "application/json",
                    "{\"errorCode\":\"SD_CARD_READ_FAILED\",\"error\":\"Failed to re-open log file.\"}");
        return;
    }

    server.setContentLength(CONTENT_LENGTH_UNKNOWN);
    server.send(200, "application/json", "");
    server.sendContent("{\"sdCardAvailable\":true,\"timestampBasis\":\"uptime_seconds\",\"totalStored\":");
    server.sendContent(String(totalLines));
    server.sendContent(",\"logs\":[");

    int currentIdx = 0;
    bool firstSent = true;
    while (fRead.available()) {
        String line = fRead.readStringUntil('\n');
        line.trim();
        if (line.length() <= 2 || line[0] != '{') continue;
        if (currentIdx >= skipLines) {
            if (!firstSent) server.sendContent(",");
            server.sendContent(line);
            firstSent = false;
        }
        currentIdx++;
        yield();
    }
    fRead.close();

    server.sendContent("]}");
    server.sendContent("");
}
