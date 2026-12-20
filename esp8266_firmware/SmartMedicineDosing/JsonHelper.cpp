#include "JsonHelper.h"
#include <math.h>

static void skipWhitespace(const String& s, int& pos) {
    while (pos < (int)s.length()) {
        char c = s[pos];
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
            pos++;
        } else {
            break;
        }
    }
}

static bool parseJsonString(const String& s, int& pos, String& out) {
    if (pos >= (int)s.length() || s[pos] != '"') return false;
    pos++; // skip opening quote
    out = "";
    while (pos < (int)s.length()) {
        char c = s[pos++];
        if (c == '"') {
            return true;
        }
        if (c == '\\') {
            if (pos >= (int)s.length()) return false;
            char esc = s[pos++];
            switch (esc) {
                case '"': out += '"'; break;
                case '\\': out += '\\'; break;
                case '/': out += '/'; break;
                case 'n': out += '\n'; break;
                case 'r': out += '\r'; break;
                case 't': out += '\t'; break;
                default: out += esc; break;
            }
        } else {
            out += c;
        }
    }
    return false;
}

bool FlatJsonObject::parse(const String& body) {
    count_ = 0;
    int pos = 0;
    skipWhitespace(body, pos);
    if (pos >= (int)body.length() || body[pos] != '{') return false;
    pos++;

    skipWhitespace(body, pos);
    if (pos < (int)body.length() && body[pos] == '}') return true; // empty {}

    while (pos < (int)body.length()) {
        skipWhitespace(body, pos);
        String key;
        if (!parseJsonString(body, pos, key)) return false;

        skipWhitespace(body, pos);
        if (pos >= (int)body.length() || body[pos] != ':') return false;
        pos++;
        skipWhitespace(body, pos);
        if (pos >= (int)body.length()) return false;

        FlatJsonField field;
        field.key = key;
        field.isString = false;
        field.isNull = false;

        if (body[pos] == '"') {
            field.isString = true;
            if (!parseJsonString(body, pos, field.rawValue)) return false;
        } else {
            int start = pos;
            while (pos < (int)body.length()) {
                char c = body[pos];
                if (c == ',' || c == '}' || c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    break;
                }
                pos++;
            }
            field.rawValue = body.substring(start, pos);
            if (field.rawValue.length() == 0) return false;
            if (field.rawValue == "null") field.isNull = true;
        }

        if (count_ < MAX_FLAT_JSON_FIELDS) {
            fields_[count_++] = field;
        }

        skipWhitespace(body, pos);
        if (pos >= (int)body.length()) return false;
        if (body[pos] == ',') {
            pos++;
            continue;
        }
        if (body[pos] == '}') {
            return true;
        }
        return false;
    }
    return false;
}

int FlatJsonObject::findIndex(const char* key) const {
    for (int i = 0; i < count_; i++) {
        if (fields_[i].key == key) return i;
    }
    return -1;
}

bool FlatJsonObject::hasKey(const char* key) const {
    return findIndex(key) >= 0;
}

bool FlatJsonObject::isNullValue(const char* key) const {
    int idx = findIndex(key);
    return idx >= 0 && fields_[idx].isNull;
}

bool FlatJsonObject::getString(const char* key, String& out) const {
    int idx = findIndex(key);
    if (idx < 0 || fields_[idx].isNull) return false;
    out = fields_[idx].rawValue;
    return true;
}

bool FlatJsonObject::getDouble(const char* key, double& out) const {
    int idx = findIndex(key);
    if (idx < 0 || fields_[idx].isNull) return false;
    const String& val = fields_[idx].rawValue;
    if (val.length() == 0) return false;
    char* endPtr = nullptr;
    double parsed = strtod(val.c_str(), &endPtr);
    if (endPtr == val.c_str() || *endPtr != '\0' || isnan(parsed) || isinf(parsed)) {
        return false;
    }
    out = parsed;
    return true;
}

bool FlatJsonObject::getInt(const char* key, int& out) const {
    double d = 0.0;
    if (!getDouble(key, d)) return false;
    out = (int)lround(d);
    return true;
}

bool FlatJsonObject::getBool(const char* key, bool& out) const {
    int idx = findIndex(key);
    if (idx < 0 || fields_[idx].isNull) return false;
    String v = fields_[idx].rawValue;
    v.toLowerCase();
    if (v == "true" || v == "1") {
        out = true;
        return true;
    }
    if (v == "false" || v == "0") {
        out = false;
        return true;
    }
    return false;
}

String JsonBuild::escape(const String& input) {
    String out;
    out.reserve(input.length() + 8);
    for (unsigned int i = 0; i < input.length(); i++) {
        char c = input[i];
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if ((unsigned char)c >= 0x20) {
                    out += c;
                }
                break;
        }
    }
    return out;
}

void JsonBuild::appendCommaIfNeeded(String& json, bool& first) {
    if (!first) json += ',';
    first = false;
}

void JsonBuild::addString(String& json, bool& first, const char* key, const String& value) {
    appendCommaIfNeeded(json, first);
    json += '"';
    json += key;
    json += "\":\"";
    json += escape(value);
    json += '"';
}

void JsonBuild::addStringOrNull(String& json, bool& first, const char* key, const String& value, bool hasValue) {
    if (!hasValue || value.length() == 0) {
        appendCommaIfNeeded(json, first);
        json += '"';
        json += key;
        json += "\":null";
    } else {
        addString(json, first, key, value);
    }
}

void JsonBuild::addBool(String& json, bool& first, const char* key, bool value) {
    appendCommaIfNeeded(json, first);
    json += '"';
    json += key;
    json += "\":";
    json += (value ? "true" : "false");
}

void JsonBuild::addBoolOrNull(String& json, bool& first, const char* key, bool value, bool hasValue) {
    appendCommaIfNeeded(json, first);
    json += '"';
    json += key;
    json += "\":";
    if (!hasValue) {
        json += "null";
    } else {
        json += (value ? "true" : "false");
    }
}

void JsonBuild::addInt(String& json, bool& first, const char* key, long value) {
    appendCommaIfNeeded(json, first);
    json += '"';
    json += key;
    json += "\":";
    json += String(value);
}

void JsonBuild::addIntOrNull(String& json, bool& first, const char* key, long value, bool hasValue) {
    appendCommaIfNeeded(json, first);
    json += '"';
    json += key;
    json += "\":";
    if (!hasValue) json += "null";
    else json += String(value);
}

void JsonBuild::addDoubleOrNull(String& json, bool& first, const char* key, double value, bool hasValue, int decimals) {
    appendCommaIfNeeded(json, first);
    json += '"';
    json += key;
    json += "\":";
    if (!hasValue || isnan(value) || isinf(value)) {
        json += "null";
    } else {
        json += String(value, decimals);
    }
}
