#ifndef JSON_HELPER_H
#define JSON_HELPER_H

#include <Arduino.h>

struct FlatJsonField {
    String key;
    String rawValue;
    bool isString;
    bool isNull;
};

#define MAX_FLAT_JSON_FIELDS 24

class FlatJsonObject {
public:
    bool parse(const String& body);

    bool hasKey(const char* key) const;
    bool getString(const char* key, String& out) const;
    bool getDouble(const char* key, double& out) const;
    bool getInt(const char* key, int& out) const;
    bool getBool(const char* key, bool& out) const;
    bool isNullValue(const char* key) const;

private:
    FlatJsonField fields_[MAX_FLAT_JSON_FIELDS];
    int count_ = 0;
    int findIndex(const char* key) const;
};

namespace JsonBuild {
    String escape(const String& input);
    void appendCommaIfNeeded(String& json, bool& first);
    void addString(String& json, bool& first, const char* key, const String& value);
    void addStringOrNull(String& json, bool& first, const char* key, const String& value, bool hasValue);
    void addBool(String& json, bool& first, const char* key, bool value);
    void addBoolOrNull(String& json, bool& first, const char* key, bool value, bool hasValue);
    void addInt(String& json, bool& first, const char* key, long value);
    void addIntOrNull(String& json, bool& first, const char* key, long value, bool hasValue);
    void addDoubleOrNull(String& json, bool& first, const char* key, double value, bool hasValue, int decimals = 2);
}

#endif // JSON_HELPER_H
