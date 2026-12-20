#ifndef CONFIG_PIN_MAP_H
#define CONFIG_PIN_MAP_H

#include <Arduino.h>

// ============================================================================
//  Smart Medicine Dosing System — ESP8266 NodeMCU Hardware & Pin Configuration
//  VERIFY THESE GPIO PINS AND RELAY POLARITY AGAINST YOUR PHYSICAL WIRING
//  BEFORE CONNECTING AC/DC PUMP POWER.
// ============================================================================

#define FIRMWARE_VERSION        "1.0.0"
#define DEVICE_IDENTITY         "ESP8266-NODEMCU-01"

// --- GPIO Pin Mapping (ESP8266 NodeMCU v2/v3) ---
// Error LED: User-specified on D0 (GPIO16). Active HIGH (HIGH = Error LED ON).
#define PIN_ERROR_LED           D0      // GPIO16
#define ERROR_LED_ACTIVE_HIGH   true

// Pump Relay Module: D1 (GPIO5) has no boot-strapping restrictions.
// Standard optocoupler relay modules are Active LOW (LOW = Pump ON, HIGH = Pump OFF).
// Set RELAY_ACTIVE_LOW to false if your relay module activates on HIGH.
#define PIN_PUMP_RELAY          D1      // GPIO5
#define RELAY_ACTIVE_LOW        true

// JSN-SR04T Waterproof Ultrasonic Sensor (Mode 0 Trigger/Echo):
// D2 (GPIO4) has no boot-strapping restrictions (safe even though ECHO idles LOW).
// D8 (GPIO15) has a board pull-down; TRIG idles LOW so boot succeeds cleanly.
#define PIN_ULTRASONIC_ECHO     D2      // GPIO4 (use 5V->3.3V resistor divider on ECHO)
#define PIN_ULTRASONIC_TRIG     D8      // GPIO15

// SPI microSD Card Module (Hardware SPI: SCK=D5/GPIO14, MISO=D6/GPIO12, MOSI=D7/GPIO13)
// CS on D4 (GPIO2) idles HIGH via pull-up, avoiding D8/GPIO15 pull-up boot failures.
#define PIN_SD_CS               D4      // GPIO2

// Optional Float Switch (disabled by default; enable only if physically wired)
#define FLOAT_SWITCH_ENABLED    false
#define PIN_FLOAT_SWITCH        D3      // GPIO0 (INPUT_PULLUP; LOW = tank water present / switch closed)
#define FLOAT_SWITCH_ACTIVE_LOW true

// --- Relay Logic Levels ---
#if RELAY_ACTIVE_LOW
  #define RELAY_ON_LEVEL        LOW
  #define RELAY_OFF_LEVEL       HIGH
#else
  #define RELAY_ON_LEVEL        HIGH
  #define RELAY_OFF_LEVEL       LOW
#endif

#if ERROR_LED_ACTIVE_HIGH
  #define ERROR_LED_ON_LEVEL    HIGH
  #define ERROR_LED_OFF_LEVEL   LOW
#else
  #define ERROR_LED_ON_LEVEL    LOW
  #define ERROR_LED_OFF_LEVEL   HIGH
#endif

// --- Wi-Fi Hotspot (AP) & HTTP Basic Auth Defaults ---
// Restricted strictly to trusted local-network testing (plain HTTP Basic Auth).
#define AP_DEFAULT_SSID         "MedicineDosing_ESP"
#define AP_DEFAULT_PASS         "Medicine123"
#define HTTP_SERVER_PORT        80

#define AUTH_DEFAULT_USER       "admin"
#define AUTH_DEFAULT_PASS       "ESP8266_Admin_123"

// --- Sensor, Pump & Dosing Safety Constants ---
#define ULTRASONIC_SAMPLE_COUNT       5
#define ULTRASONIC_PING_TIMEOUT_US    30000UL   // ~500 cm max timeout
#define ULTRASONIC_MIN_VALID_CM       2.0
#define ULTRASONIC_MAX_VALID_CM       450.0
#define ULTRASONIC_MAX_SPREAD_CM      6.0
#define SENSOR_FAIL_THRESHOLD         3

#define MIN_PUMP_TEST_SEC             3
#define MAX_PUMP_RUN_SEC              300
#define DEFAULT_AUTO_INTERVAL_MIN     30
#define MIN_AUTO_INTERVAL_MIN         1
#define MAX_AUTO_INTERVAL_MIN         1440
#define DOSING_MIN_DELTA_ML           1.0
#define MEDICINE_LOW_PERCENT          15.0

#endif // CONFIG_PIN_MAP_H
