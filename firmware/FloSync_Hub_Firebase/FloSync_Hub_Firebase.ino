/*
   ==========================================================================
          FloSync Hub v2.2.0 — Complete Production Firmware (ESP8266)
   ==========================================================================
   Board: LOLIN(WEMOS) D1 mini (ESP8266) — Single-Hub Wired HC-SR04

   Key Upgrades in v2.2.0:
     - Fixes BearSSL `mConnectBasicClient` error & OOM resets (sets 4096/1024
       BSSL buffer + 2048 response size BEFORE Firebase.begin + 5s timeouts).
     - Eliminates sensor & relay lag completely:
         * Non-blocking 200ms single-ping HC-SR04 sampling (5-sample median/1s).
         * Relay pulse guard: zero Firebase I/O while a 500ms relay pulse runs.
         * Single-request Firebase JSON command polling (replaces 10 slow GETs).
         * Automatic 10s Firebase error backoff so offline/slow internet never
           stalls relays, sensor, button, or Local Web UI.
     - Fixes local-vs-cloud pump conflict (pushes local state before polling).
     - Full Unclaimed Device Lifecycle: runs locally without touching /devices
       until claimed; registers once under /unclaimed_devices/<serial>.
     - Lean delta telemetry: removes waterDistanceCm from Firebase; pushes
       waterLevel only when % moves beyond +/-0.7% hysteresis.
     - Full Local Web UI (192.168.4.1 & LAN): animated tank bar, Wi-Fi scanner,
       pre-filled PIN-protected Calibration & Dry-Run form, runtime stats,
       device diagnostics, and remote reboot.
*/

#include <Arduino.h>
#include <ESP8266WiFi.h>
#include <ESP8266WebServer.h>
#include <ESP8266httpUpdate.h>
#include <WiFiClientSecure.h>
#include <ArduinoOTA.h>
#include <EEPROM.h>
#include <FirebaseESP8266.h>
#include <time.h>
#include <Ticker.h>
#include "FloSyncConfig.h"

// ==========================================================
// FIREBASE & TIME CONFIGURATION
// ==========================================================
#define FIREBASE_HOST "flosync0-default-rtdb.asia-southeast1.firebasedatabase.app"
#define FIREBASE_AUTH "gUltr1ookseT3VZqh2oiIJkN0HdbG0SrJyHRojk9"
#define FIRMWARE_VERSION "2.6.0-wired-fb"

#define NTP_GMT_OFFSET_SEC 19800  // UTC+5:30 IST
#define NTP_DST_OFFSET_SEC 0

// ==========================================================
// HARDWARE PINOUT (LOLIN / WEMOS D1 MINI)
// ==========================================================
#define PIN_TRIG        D5
#define PIN_ECHO        D6
#define PIN_START_RELAY D1 // IN1: Submersible START pulse / Normal Motor ON-OFF latch
#define PIN_STOP_RELAY  D2 // IN2: Submersible STOP pulse (unused in Normal Motor mode)
#define PIN_BUTTON      D7
#define PIN_LED_RED     D0
#define PIN_LED_GREEN   D3
#define PIN_LED_BLUE    D8

// ==========================================================
// MOTOR UNIT TYPE & RELAY POLARITY FLAGS
// ==========================================================
// Default factory motor type (runtime-configurable from the FloSync Android App & saved to EEPROM):
//   true  -> Submersible Starter (push-button: 500ms pulse on IN1 to START, 500ms pulse on IN2 to STOP)
//   false -> Normal Motor (direct latch: IN1 closes circuit while ON, opens circuit when OFF; IN2 unused)
#define MOTOR_TYPE_SUBMERSIBLE true

// Most 2-channel relay modules are Active-LOW (LOW = Relay ON/Closed, HIGH = Relay OFF/Open).
// Set to true for Active-LOW relays (fixes default-ON / inverted behavior), or false for Active-HIGH relays.
#define RELAY_ACTIVE_LOW true
#define RELAY_ON  (RELAY_ACTIVE_LOW ? LOW  : HIGH)
#define RELAY_OFF (RELAY_ACTIVE_LOW ? HIGH : LOW)

// Set to true if your RGB LED common pin connects to 3.3V/5V (Common Anode)
// Set to false if your RGB LED common pin connects to GND (Common Cathode)
#define LED_COMMON_ANODE false

// ==========================================================
// TIMING & SENSOR CONSTANTS
// ==========================================================
const unsigned long RELAY_PULSE_MS             = 500;
const unsigned long SENSOR_PING_INTERVAL_MS    = 200;    // 5 non-blocking pings = 1.0s median
const unsigned long BUTTON_DEBOUNCE_MS         = 40;
const unsigned long BUTTON_MODE_TOGGLE_MS      = 2000;   // Hold 2s-5s: Toggle Auto/Manual
const unsigned long BUTTON_SMARTCONFIG_MS      = 5000;   // Hold 5s-10s: Start SmartConfig
const unsigned long BUTTON_WIFI_RESET_MS       = 10000;  // Hold >=10s: Clear Wi-Fi & start AP
const unsigned long SMARTCONFIG_TIMEOUT_MS     = 120000; // Auto-exit SmartConfig after 2 min
const unsigned long STA_BOOT_TIMEOUT_MS        = 12000;
const unsigned long STA_OFFLINE_AP_DELAY_MS    = 20000;  // Start fallback AP after 20s offline
const unsigned long STA_SCAN_INTERVAL_MS       = 6000;   // Background scan every 6s when offline
const unsigned long STA_CONNECT_WINDOW_MS      = 8000;   // Wait 8s for DHCP when SSID found
const unsigned long FB_TELEMETRY_CHECK_MS       = 800;    // Delta telemetry check (~0.8s real-time)
const unsigned long FB_COOP_GAP_MS              = 120;    // Guaranteed local-CPU breathing gap AFTER every Firebase op
const unsigned long FB_CLAIM_CHECK_INTERVAL_MS  = 5000;   // Unclaimed -> Claimed check every 5s
const unsigned long FB_OWNER_VERIFY_INTERVAL_MS = 15000;  // Claimed -> Unclaimed verify every 15s
const unsigned long FB_UNCLAIMED_PING_POLL_MS   = 800;    // Fast unclaimed PING -> PONG check
const unsigned long FB_ERROR_BACKOFF_MS         = 5000;
const unsigned long FB_TRANSIENT_BACKOFF_MS     = 1800;   // Fast recovery on transient TCP/TLS blips
const unsigned long RUNTIME_SAVE_INTERVAL_MS    = 60000;
const float WATER_LEVEL_HYSTERESIS_PCT          = 0.7f;

const float MAX_VALID_DISTANCE_CM = 400.0f;
const float MIN_VALID_DISTANCE_CM = 2.0f;
const uint8_t SENSOR_FAULT_LIMIT  = 5;

const IPAddress AP_LOCAL_IP(192, 168, 4, 1);
const IPAddress AP_GATEWAY(192, 168, 4, 1);
const IPAddress AP_SUBNET(255, 255, 255, 0);

// ==========================================================
// STATE & GLOBALS
// ==========================================================
enum SystemMode : uint8_t { MODE_AUTO = 0, MODE_MANUAL = 1 };
enum DryRunState : uint8_t { DR_IDLE = 0, DR_MONITORING = 1, DR_COOLDOWN = 2, DR_FAULT = 3 };

FloSyncEEPROM deviceData;
// Lazy-allocated AFTER clean-boot OTA so ESP8266 keeps maximum contiguous heap (~35KB+) for BearSSL HTTPS OTA!
ESP8266WebServer* serverPtr = nullptr;
FirebaseData* fbDataPtr = nullptr;
FirebaseConfig* fbConfigPtr = nullptr;
FirebaseAuth* fbAuthPtr = nullptr;
#define server   (*serverPtr)
#define fbData   (*fbDataPtr)
#define fbConfig (*fbConfigPtr)
#define fbAuth   (*fbAuthPtr)

String deviceBasePath = "";
String unclaimedPath = "";
bool firebaseInitialized = false;
bool firebaseBootSynced = false;
bool deviceClaimed = false;
bool claimStatusChecked = false;
bool unclaimedRegistered = false;
bool localConfigDirty = false;
bool apFallbackActive = false;
bool smartConfigActive = false;
bool otaEnabled = false;
String lastFirebaseError = "";

bool wasWiFiConnected = false;
bool staScanInProgress = false;
bool pendingWifiConnect = false;
unsigned long pendingWifiConnectAtMs = 0;
uint8_t staScanMissCount = 0;
unsigned long staDisconnectedSince = 0;
unsigned long lastStaScanTime = 0;
unsigned long staConnectWaitUntilMs = 0;
unsigned long lastTelemetryCheckTime = 0;
unsigned long lastFbPollTickTime = 0;
unsigned long lastClaimCheckTime = 0;
unsigned long lastOwnerVerifyTime = 0;
unsigned long lastUnclaimedPingPollTime = 0;
unsigned long fbBackoffUntilMs = 0;
bool telemetryDirty = true;
uint8_t fbBootSyncStep = 0;      // 0=config, 1=schedules, 2=next_log_slot, 3=metadata, 4=done
uint8_t fbPollStep = 0;          // 8-step fast real-time leaf ring
uint8_t fbBgPollStep = 0;        // 9-step rotating background control leaf ring
int cachedNextLogSlot = 1;
bool pendingReboot = false;
unsigned long pendingRebootAtMs = 0;

enum RemoteWifiScanState : uint8_t { RSCAN_IDLE = 0, RSCAN_SCANNING = 1, RSCAN_UPLOAD_NET = 2, RSCAN_SET_IDLE = 3 };
RemoteWifiScanState remoteWifiScanState = RSCAN_IDLE;

// Change-driven delta telemetry cache
bool hasPushedInitialTelemetry = false;
int lastPushedWaterLevel = -1;
bool lastPushedPumpRunning = false;
uint8_t lastPushedMode = 255;
String lastPushedSensorStatus = "";
bool lastPushedFault = false;
String lastPushedFaultReason = "";
String lastPushedDryRunState = "";
int lastPushedCooldownRemaining = -1;
int lastPushedAutoResumeRemainingMin = -1;
unsigned long lastPushedLastRunDuration = 0;
String bootOtaResultStatus = "";

// Non-blocking HC-SR04 rolling buffer (5 samples x 200ms = 1.0s)
float sensorBatch[5];
uint8_t sensorBatchIndex = 0;
uint8_t sensorValidCount = 0;
unsigned long lastSensorPingMs = 0;
float rawDistance = 0.0f;
float filteredDistance = 0.0f;
float waterLevelPercent = 0.0f;
bool sensorInitialized = false;
uint8_t consecutiveSensorErrors = 0;

// Pump, Fault, Dry Run, Auto-Resume, Timer & Weekly Scheduler state
SystemMode currentMode = MODE_AUTO;
unsigned long manualModeStartedMs = 0;
int autoResumeRemainingMin = 0;
bool pumpRunning = false;

// Countdown Run Timer state
bool timerActive = false;
bool timerRespectSensorCut = true;
unsigned long timerDurationSec = 0;
unsigned long timerStartedMs = 0;
int timerRemainingSec = 0;
bool lastPushedTimerActive = false;
int lastPushedTimerRemainingSec = -1;

// Weekly NTP Scheduler state (6 EEPROM-persisted slots)
ScheduleTable scheduleTable;
int8_t activeScheduleSlot = -1;
int32_t lastScheduleStartKey = -1;
int32_t lastScheduleEndKey = -1;
unsigned long lastScheduleCheckMs = 0;
bool faultActive = false;
String faultReason = "NONE";
bool manualOverride = false;
bool overrideActive = false;
unsigned long pumpStartEpochMs = 0;
unsigned long lastRunDurationSec = 0;

DryRunState dryRunState = DR_IDLE;
uint8_t dryRunRetryCount = 0;
float dryRunBaselineLevel = 0.0f;
unsigned long dryRunWindowStartMs = 0;
unsigned long dryRunCooldownStartMs = 0;
int dryRunCooldownRemainingSec = 0;

// Non-blocking 500ms relay pulse state
bool startPulseActive = false;
bool stopPulseActive = false;
unsigned long pulseStartTime = 0;

// Hardware-interrupt button capture (never misses a tap or mis-measures hold during network I/O!)
volatile bool isrButtonPressed = false;
volatile unsigned long isrButtonDownMs = 0;
volatile unsigned long isrLastEdgeMs = 0;
volatile bool isrHasReleaseEvent = false;
volatile unsigned long isrReleaseHoldMs = 0;
volatile bool isrLongResetConsumed = false;

// Cooperative 20ms ESP8266 Ticker keeps relay pulse timing & LED animations smooth mid-HTTPS!
Ticker realtimeTicker;

unsigned long smartConfigStartedAt = 0;
unsigned long ledFeedbackUntilMs = 0;
bool ledFeedbackR = false, ledFeedbackG = false, ledFeedbackB = false;
unsigned long lastRuntimeSave = 0;

// Pending cloud log queue (prevents blocking relay clicks with extra HTTPS calls)
String pendingLogMessage = "";

void startPump(const char* sourceLog, bool allowDuringSensorFault = false);
void stopPump(const char* sourceLog);
void queueCloudLog(const String& message);
void saveEEPROM();
void enterFallbackAP();
void stopFallbackAP();
void connectHomeWiFi(bool blockingBoot);
void setupWebServer();

// ==========================================================
// HELPERS & EEPROM
// ==========================================================

String escapeJsonString(const String& input) {
  String out;
  out.reserve(input.length() + 4);
  for (size_t i = 0; i < input.length(); i++) {
    char c = input[i];
    if (c == '\\') out += "\\\\";
    else if (c == '"') out += "\\\"";
    else if (c == '\n') out += "\\n";
    else if (c == '\r') out += "\\r";
    else if (c == '\t') out += "\\t";
    else out += c;
  }
  return out;
}

String getDryRunStateString() {
  switch (dryRunState) {
    case DR_MONITORING: return "MONITORING";
    case DR_COOLDOWN:   return "COOLDOWN";
    case DR_FAULT:      return "FAULT";
    default:            return "IDLE";
  }
}

String getFormattedTimestamp() {
  time_t now = time(nullptr);
  if (now > 1600000000) {
    struct tm* t = localtime(&now);
    char buf[24];
    snprintf(buf, sizeof(buf), "%04d-%02d-%02d %02d:%02d:%02d",
             t->tm_year + 1900, t->tm_mon + 1, t->tm_mday,
             t->tm_hour, t->tm_min, t->tm_sec);
    return String(buf);
  }
  char fallback[24];
  snprintf(fallback, sizeof(fallback), "uptime-%lus", millis() / 1000UL);
  return String(fallback);
}

void applyDefaultUserConfig() {
  deviceData.user.magic = FLOSYNC_MAGIC;
  deviceData.user.version = FLOSYNC_CONFIG_VERSION;
  deviceData.user.sensorToBottom = DEFAULT_SENSOR_TO_BOTTOM_CM;
  deviceData.user.usableHeight = DEFAULT_USABLE_HEIGHT_CM;
  deviceData.user.tankCapacityLiters = DEFAULT_TANK_CAPACITY_LITERS;
  deviceData.user.pumpOnLevel = DEFAULT_PUMP_ON_LEVEL;
  deviceData.user.pumpOffLevel = DEFAULT_PUMP_OFF_LEVEL;
  deviceData.user.dryRunEnabled = DEFAULT_DRY_RUN_ENABLED;
  deviceData.user.dryRunTimeoutSec = DEFAULT_DRY_RUN_TIMEOUT_SEC;
  deviceData.user.dryRunMinRisePct = DEFAULT_DRY_RUN_MIN_RISE_PCT;
  deviceData.user.dryRunRetryCooldownSec = DEFAULT_DRY_RUN_COOLDOWN_SEC;
  deviceData.user.autoResumeMinutes = DEFAULT_AUTO_RESUME_MINUTES;
  deviceData.user.autoResumeConfigured = 1;
  deviceData.user.motorType = MOTOR_TYPE_SUBMERSIBLE ? MOTOR_TYPE_VAL_SUBMERSIBLE : MOTOR_TYPE_VAL_NORMAL;
  deviceData.user.motorTypeConfigured = 1;
}

inline bool isSubmersibleMotor() {
  return deviceData.user.motorType != MOTOR_TYPE_VAL_NORMAL;
}

inline const char* getMotorTypeString() {
  return isSubmersibleMotor() ? "submersible" : "normal";
}

void saveEEPROM() {
  deviceData.runtime.lastMode = (uint8_t)currentMode;
  deviceData.runtime.lastPumpRunning = pumpRunning;
  deviceData.runtime.lastRunDurationSec = lastRunDurationSec;
  EEPROM.put(0, deviceData);
  EEPROM.commit();
}

void saveSchedulesEEPROM() {
  scheduleTable.magic = FLOSYNC_SCHEDULE_MAGIC;
  scheduleTable.version = 1;
  EEPROM.put(FLOSYNC_SCHEDULE_EEPROM_OFFSET, scheduleTable);
  EEPROM.commit();
}

void loadSchedulesEEPROM() {
  EEPROM.get(FLOSYNC_SCHEDULE_EEPROM_OFFSET, scheduleTable);
  if (scheduleTable.magic != FLOSYNC_SCHEDULE_MAGIC) {
    memset(&scheduleTable, 0, sizeof(scheduleTable));
    scheduleTable.magic = FLOSYNC_SCHEDULE_MAGIC;
    scheduleTable.version = 1;
    saveSchedulesEEPROM();
  }
}

void loadEEPROM() {
  EEPROM.begin(FLOSYNC_EEPROM_SIZE);
  EEPROM.get(0, deviceData);

  if (deviceData.factory.magic != FLOSYNC_MAGIC) {
    Serial.println("[EEPROM] Unprovisioned! Creating fallback identity.");
    memset(&deviceData, 0, sizeof(deviceData));
    deviceData.factory.magic = FLOSYNC_MAGIC;
    deviceData.factory.version = FLOSYNC_CONFIG_VERSION;
    snprintf(deviceData.factory.deviceId, sizeof(deviceData.factory.deviceId), "FS-UNPROV-%06X", ESP.getChipId());
    snprintf(deviceData.factory.serialNumber, sizeof(deviceData.factory.serialNumber), "UNPROV%06X", ESP.getChipId());
    snprintf(deviceData.factory.apSsid, sizeof(deviceData.factory.apSsid), "FloSync-%06X", ESP.getChipId());
    strncpy(deviceData.factory.apPassword, "FloSync1234", sizeof(deviceData.factory.apPassword) - 1);
    strncpy(deviceData.factory.devicePin, "123456", sizeof(deviceData.factory.devicePin) - 1);
    strncpy(deviceData.factory.hardwareRevision, DEFAULT_HARDWARE_REVISION, sizeof(deviceData.factory.hardwareRevision) - 1);
    applyDefaultUserConfig();
    deviceData.wifi.magic = FLOSYNC_MAGIC;
    deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
    deviceData.runtime.magic = FLOSYNC_MAGIC;
    deviceData.runtime.version = FLOSYNC_CONFIG_VERSION;
    saveEEPROM();
  } else if (deviceData.factory.version < FLOSYNC_CONFIG_VERSION || deviceData.user.version < FLOSYNC_CONFIG_VERSION) {
    Serial.println("[EEPROM] Migrating v1 -> v2 while preserving factory identity.");
    FactoryData preserved = deviceData.factory;
    preserved.version = FLOSYNC_CONFIG_VERSION;
    memset(&deviceData, 0, sizeof(deviceData));
    deviceData.factory = preserved;
    applyDefaultUserConfig();
    deviceData.wifi.magic = FLOSYNC_MAGIC;
    deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
    deviceData.runtime.magic = FLOSYNC_MAGIC;
    deviceData.runtime.version = FLOSYNC_CONFIG_VERSION;
    saveEEPROM();
  }

  if (deviceData.user.sensorToBottom < 20.0f || deviceData.user.sensorToBottom > 400.0f) deviceData.user.sensorToBottom = DEFAULT_SENSOR_TO_BOTTOM_CM;
  if (deviceData.user.usableHeight < 10.0f || deviceData.user.usableHeight >= deviceData.user.sensorToBottom) deviceData.user.usableHeight = deviceData.user.sensorToBottom - 10.0f;
  if (deviceData.user.tankCapacityLiters < 50) deviceData.user.tankCapacityLiters = DEFAULT_TANK_CAPACITY_LITERS;
  if (deviceData.user.pumpOnLevel < 0.0f || deviceData.user.pumpOnLevel >= deviceData.user.pumpOffLevel) {
    deviceData.user.pumpOnLevel = DEFAULT_PUMP_ON_LEVEL;
    deviceData.user.pumpOffLevel = DEFAULT_PUMP_OFF_LEVEL;
  }
  if (deviceData.user.dryRunTimeoutSec < 15) deviceData.user.dryRunTimeoutSec = DEFAULT_DRY_RUN_TIMEOUT_SEC;
  if (deviceData.user.dryRunMinRisePct < 1) deviceData.user.dryRunMinRisePct = DEFAULT_DRY_RUN_MIN_RISE_PCT;
  if (deviceData.user.dryRunRetryCooldownSec < 30) deviceData.user.dryRunRetryCooldownSec = DEFAULT_DRY_RUN_COOLDOWN_SEC;
  if (deviceData.user.autoResumeConfigured == 0) {
    deviceData.user.autoResumeMinutes = DEFAULT_AUTO_RESUME_MINUTES;
    deviceData.user.autoResumeConfigured = 1;
    saveEEPROM();
  } else if (deviceData.user.autoResumeMinutes > 1440) {
    deviceData.user.autoResumeMinutes = DEFAULT_AUTO_RESUME_MINUTES;
  }
  if (deviceData.user.motorTypeConfigured != 1) {
    deviceData.user.motorType = MOTOR_TYPE_SUBMERSIBLE ? MOTOR_TYPE_VAL_SUBMERSIBLE : MOTOR_TYPE_VAL_NORMAL;
    deviceData.user.motorTypeConfigured = 1;
    saveEEPROM();
  } else if (deviceData.user.motorType > MOTOR_TYPE_VAL_NORMAL) {
    deviceData.user.motorType = MOTOR_TYPE_VAL_SUBMERSIBLE;
  }

  currentMode = (deviceData.runtime.lastMode == MODE_MANUAL) ? MODE_MANUAL : MODE_AUTO;
  if (currentMode == MODE_MANUAL && deviceData.user.autoResumeMinutes > 0) {
    manualModeStartedMs = millis();
    autoResumeRemainingMin = (int)deviceData.user.autoResumeMinutes;
  } else {
    autoResumeRemainingMin = 0;
  }
  lastRunDurationSec = deviceData.runtime.lastRunDurationSec;
  deviceBasePath = "/devices/" + String(deviceData.factory.serialNumber);
  unclaimedPath = "/unclaimed_devices/" + String(deviceData.factory.serialNumber);

  loadSchedulesEEPROM();

  Serial.println("[ID] Device ID     : " + String(deviceData.factory.deviceId));
  Serial.println("[ID] Serial Number : " + String(deviceData.factory.serialNumber));
  Serial.println("[FB] Claimed Path  : " + deviceBasePath);
  Serial.println("[FB] Unclaimed Path: " + unclaimedPath);
}

// ==========================================================
// RGB STATUS LED & RELAY CONTROL (INSTANT, NON-BLOCKING)
// ==========================================================

void setLED(bool r, bool g, bool b) {
  uint8_t onLevel  = LED_COMMON_ANODE ? LOW  : HIGH;
  uint8_t offLevel = LED_COMMON_ANODE ? HIGH : LOW;
  digitalWrite(PIN_LED_RED,   r ? onLevel : offLevel);
  digitalWrite(PIN_LED_GREEN, g ? onLevel : offLevel);
  digitalWrite(PIN_LED_BLUE,  b ? onLevel : offLevel);
}

void triggerLedFeedback(bool r, bool g, bool b, unsigned long durationMs = 1000) {
  ledFeedbackR = r;
  ledFeedbackG = g;
  ledFeedbackB = b;
  ledFeedbackUntilMs = millis() + durationMs;
}

void getWaterLevelLedColor(bool& r, bool& g, bool& b) {
  if (!sensorInitialized) {
    // Waiting for first valid sonar reading -> White
    r = true; g = true; b = true;
    return;
  }
  float lowThresh  = deviceData.user.pumpOnLevel;                         // default 25%
  float highThresh = min(75.0f, deviceData.user.pumpOffLevel - 5.0f);     // default 75%
  if (highThresh <= lowThresh + 5.0f) highThresh = lowThresh + 5.0f;

  if (waterLevelPercent <= lowThresh) {
    r = true;  g = false; b = false; // Low water -> Red
  } else if (waterLevelPercent < highThresh) {
    r = true;  g = true;  b = false; // Medium water -> Yellow
  } else {
    r = false; g = true;  b = false; // High / Full -> Green
  }
}

void updateStatusLED() {
  unsigned long now = millis();
  bool blinkFast = ((now / 200) % 2) == 0;  // 200ms urgent/pairing blink
  bool blinkAlt  = ((now / 250) % 2) == 0;  // 250ms alternating blink
  bool blinkSlow = ((now / 750) % 2) == 0;  // 750ms calm pump-running blink

  // 1. Live visual cue while holding the hardware button (read directly from ISR state)
  if (isrButtonPressed && !isrLongResetConsumed) {
    unsigned long held = now - isrButtonDownMs;
    if (held >= BUTTON_SMARTCONFIG_MS) {
      setLED(false, false, blinkFast);      // 5s-10s hold -> Fast Blue (SmartConfig on release)
      return;
    } else if (held >= BUTTON_MODE_TOGGLE_MS) {
      setLED(false, true, true);            // 2s-5s hold -> Solid Cyan (Auto/Manual toggle on release)
      return;
    }
  }

  // 2. Brief confirmation flash (e.g. Auto/Manual mode toggle or Wi-Fi reset)
  if (ledFeedbackUntilMs > 0 && (long)(ledFeedbackUntilMs - now) > 0) {
    bool pulse = ((now / 150) % 2) == 0;
    setLED(pulse && ledFeedbackR, pulse && ledFeedbackG, pulse && ledFeedbackB);
    return;
  }

  // 3. SmartConfig Wi-Fi pairing active -> Fast Blue blink
  if (smartConfigActive) {
    setLED(false, false, blinkFast);
    return;
  }

  // 4. Fault locks -> Distinct urgent warning patterns (100% non-blocking)
  if (faultActive) {
    if (faultReason == "SENSOR") {
      if (pumpRunning) {
        // Motor manually running during Sensor Fault -> Fast Red / Yellow warning blink
        setLED(true, blinkFast, false);
      } else {
        // Sensor fault (pump off) -> Alternating Red / Blue warning blink
        setLED(blinkAlt, false, !blinkAlt);
      }
    } else {
      setLED(blinkFast, false, false);      // Dry-run fault -> Fast Blinking Red
    }
    return;
  }

  // 5. Dry-run cooldown (waiting for 1x auto-retry) -> Double-blink Yellow every 2s
  if (dryRunState == DR_COOLDOWN) {
    unsigned long phase = now % 2000;
    bool on = (phase < 180) || (phase >= 360 && phase < 540);
    setLED(on, on, false);
    return;
  }

  // 6. Offline AP reminder blip (250ms Magenta once every 5s — never hides water level!)
  if (apFallbackActive && (now % 5000) < 250) {
    setLED(true, false, true);
    return;
  }

  // 7. Normal Water Level Color: Solid when pump OFF, Slow Blink in same color when pump ON
  bool wr, wg, wb;
  getWaterLevelLedColor(wr, wg, wb);
  if (pumpRunning) {
    setLED(blinkSlow && wr, blinkSlow && wg, blinkSlow && wb);
  } else {
    setLED(wr, wg, wb);
  }
}

void queueCloudLog(const String& message) {
  if (deviceClaimed) pendingLogMessage = message;
}

void updateRelayPulses() {
  if (startPulseActive && (millis() - pulseStartTime >= RELAY_PULSE_MS)) {
    digitalWrite(PIN_START_RELAY, RELAY_OFF);
    startPulseActive = false;
  }
  if (stopPulseActive && (millis() - pulseStartTime >= RELAY_PULSE_MS)) {
    digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
    stopPulseActive = false;
  }
}

void startPump(const char* sourceLog, bool allowDuringSensorFault) {
  if (pumpRunning) return;
  if (faultActive && !(allowDuringSensorFault && faultReason == "SENSOR")) return;
  if (isSubmersibleMotor()) {
    digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
    digitalWrite(PIN_START_RELAY, RELAY_ON);
    startPulseActive = true;
    stopPulseActive = false;
    pulseStartTime = millis();
  } else {
    // Normal Motor: IN1 relay stays energized (circuit closed) while motor is ON
    digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
    digitalWrite(PIN_START_RELAY, RELAY_ON);
    startPulseActive = false;
    stopPulseActive = false;
  }

  pumpRunning = true;
  pumpStartEpochMs = millis();
  deviceData.runtime.totalPumpStarts++;
  saveEEPROM();

  if (deviceData.user.dryRunEnabled && sensorInitialized && !faultActive) {
    dryRunState = DR_MONITORING;
    dryRunBaselineLevel = waterLevelPercent;
    dryRunWindowStartMs = millis();
    dryRunCooldownRemainingSec = 0;
  } else {
    dryRunState = DR_IDLE;
  }

  telemetryDirty = true;
  Serial.println("[PUMP] START (" + String(sourceLog) + ")");
  queueCloudLog("Pump STARTED (" + String(sourceLog) + ")");
}

void stopPump(const char* sourceLog) {
  if (!pumpRunning && !startPulseActive) return;
  if (isSubmersibleMotor()) {
    digitalWrite(PIN_START_RELAY, RELAY_OFF);
    digitalWrite(PIN_STOP_RELAY, RELAY_ON);
    stopPulseActive = true;
    startPulseActive = false;
    pulseStartTime = millis();
  } else {
    // Normal Motor: IN1 relay de-energizes (circuit open) when motor is OFF
    digitalWrite(PIN_START_RELAY, RELAY_OFF);
    digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
    startPulseActive = false;
    stopPulseActive = false;
  }

  if (pumpRunning) {
    unsigned long runSec = (millis() - pumpStartEpochMs) / 1000UL;
    lastRunDurationSec = runSec;
    deviceData.runtime.totalPumpRuntimeSeconds += runSec;
  }

  pumpRunning = false;
  if (dryRunState == DR_MONITORING) {
    dryRunState = DR_IDLE;
    dryRunRetryCount = 0;
  }
  if (timerActive) {
    timerActive = false;
    timerRemainingSec = 0;
  }
  if (activeScheduleSlot >= 0) {
    activeScheduleSlot = -1;
  }

  saveEEPROM();
  telemetryDirty = true;
  Serial.println("[PUMP] STOP (" + String(sourceLog) + ")");
  queueCloudLog("Pump STOPPED (" + String(sourceLog) + ")");
}

void clearSystemFault(const char* source) {
  faultActive = false;
  faultReason = "NONE";
  consecutiveSensorErrors = 0;
  dryRunState = DR_IDLE;
  dryRunRetryCount = 0;
  dryRunCooldownRemainingSec = 0;
  telemetryDirty = true;
  Serial.println("[FAULT] Cleared by " + String(source));
  queueCloudLog("Fault cleared (" + String(source) + ")");
}

// ==========================================================
// NON-BLOCKING WIRED HC-SR04 SENSOR (1 PING / 200ms)
// ==========================================================

float measureSingleDistance() {
  digitalWrite(PIN_TRIG, LOW);
  delayMicroseconds(2);
  digitalWrite(PIN_TRIG, HIGH);
  delayMicroseconds(10);
  digitalWrite(PIN_TRIG, LOW);

  unsigned long dur = pulseIn(PIN_ECHO, HIGH, 26000); // ~440cm max timeout
  if (dur == 0) return -1.0f;
  float dist = (dur * 0.0343f) / 2.0f;
  return (dist < MIN_VALID_DISTANCE_CM || dist > MAX_VALID_DISTANCE_CM) ? -1.0f : dist;
}

void calculateWaterLevel() {
  float waterHeight = deviceData.user.sensorToBottom - filteredDistance;
  waterLevelPercent = constrain((waterHeight / deviceData.user.usableHeight) * 100.0f, 0.0f, 100.0f);
}

void updateSensor() {
  // Never ping during an active relay pulse to avoid EMI & keep relay timing exact
  if (startPulseActive || stopPulseActive) return;
  if (millis() - lastSensorPingMs < SENSOR_PING_INTERVAL_MS) return;
  lastSensorPingMs = millis();

  float ping = measureSingleDistance();
  if (ping > 0) sensorBatch[sensorValidCount++] = ping;
  sensorBatchIndex++;

  if (sensorBatchIndex < 5) return; // Wait until 5 pings (1.0s) are collected

  uint8_t valid = sensorValidCount;
  sensorBatchIndex = 0;
  sensorValidCount = 0;

  if (valid < 3) {
    if (consecutiveSensorErrors < SENSOR_FAULT_LIMIT) consecutiveSensorErrors++;
    if (consecutiveSensorErrors >= SENSOR_FAULT_LIMIT && (!faultActive || faultReason != "SENSOR")) {
      faultActive = true;
      faultReason = "SENSOR";
      stopPump("Sensor Fault");
      queueCloudLog("Wired sonar sensor fault detected");
      telemetryDirty = true;
      Serial.println("[SENSOR] FAULT — 5 consecutive invalid batches!");
    }
    return;
  }

  for (uint8_t i = 0; i < valid - 1; i++) {
    for (uint8_t j = i + 1; j < valid; j++) {
      if (sensorBatch[j] < sensorBatch[i]) {
        float t = sensorBatch[i]; sensorBatch[i] = sensorBatch[j]; sensorBatch[j] = t;
      }
    }
  }
  float d = sensorBatch[valid / 2];

  consecutiveSensorErrors = 0;
  if (faultActive && faultReason == "SENSOR") {
    faultActive = false;
    faultReason = "NONE";
    telemetryDirty = true;
  }

  rawDistance = d;
  if (!sensorInitialized) {
    filteredDistance = d;
    sensorInitialized = true;
  } else {
    float alpha = (fabs(d - filteredDistance) > 5.0f) ? 0.35f : 0.15f;
    filteredDistance = (alpha * d) + ((1.0f - alpha) * filteredDistance);
  }
  calculateWaterLevel();
}

// ==========================================================
// DRY RUN PROTECTION, AUTOMATION & HARDWARE BUTTON
// ==========================================================

void updateDryRunProtection() {
  if (!deviceData.user.dryRunEnabled || !sensorInitialized || faultActive) return;

  if (pumpRunning) {
    if (dryRunState != DR_MONITORING) {
      dryRunState = DR_MONITORING;
      dryRunBaselineLevel = waterLevelPercent;
      dryRunWindowStartMs = millis();
      telemetryDirty = true;
    }
    if (waterLevelPercent >= (dryRunBaselineLevel + (float)deviceData.user.dryRunMinRisePct)) {
      dryRunBaselineLevel = waterLevelPercent;
      dryRunWindowStartMs = millis();
      dryRunRetryCount = 0;
      return;
    }
    if (waterLevelPercent >= deviceData.user.pumpOffLevel) return;

    if ((millis() - dryRunWindowStartMs) / 1000UL >= deviceData.user.dryRunTimeoutSec) {
      if (waterLevelPercent > deviceData.user.pumpOnLevel) {
        // Tank already has sufficient water above low-level threshold -> stop pump & skip auto-retry!
        stopPump("Dry Run — Sufficient Water");
        dryRunState = DR_IDLE;
        dryRunRetryCount = 0;
        dryRunCooldownRemainingSec = 0;
        telemetryDirty = true;
        Serial.println("[DRY RUN] Low rise stopped pump — tank already has sufficient water, skipping auto-retry.");
        queueCloudLog("Dry run detected: pump stopped (sufficient water in tank — auto-retry skipped)");
      } else if (dryRunRetryCount == 0) {
        dryRunRetryCount = 1;
        stopPump("Dry Run — Cooldown");
        dryRunState = DR_COOLDOWN;
        dryRunCooldownStartMs = millis();
        dryRunCooldownRemainingSec = deviceData.user.dryRunRetryCooldownSec;
        telemetryDirty = true;
        Serial.println("[DRY RUN] Low rise -> pausing for cooldown before 1x retry.");
        queueCloudLog("Dry run detected: stopping pump, auto-retry scheduled after cooldown");
      } else {
        stopPump("Dry Run Fault");
        dryRunState = DR_FAULT;
        dryRunCooldownRemainingSec = 0;
        faultActive = true;
        faultReason = "DRY_RUN";
        telemetryDirty = true;
        Serial.println("[DRY RUN] Retry failed -> FAULT LOCKED.");
        queueCloudLog("Dry run fault locked after failed retry — clear fault to resume");
      }
    }
    return;
  }

  if (dryRunState == DR_COOLDOWN) {
    // If water level recovered above low-level threshold during cooldown, cancel auto-retry immediately
    if (waterLevelPercent > deviceData.user.pumpOnLevel) {
      dryRunState = DR_IDLE;
      dryRunRetryCount = 0;
      dryRunCooldownRemainingSec = 0;
      telemetryDirty = true;
      Serial.println("[DRY RUN] Sufficient water detected during cooldown -> auto-retry cancelled.");
      queueCloudLog("Dry run auto-retry skipped — sufficient water in tank");
      return;
    }
    unsigned long elapsed = (millis() - dryRunCooldownStartMs) / 1000UL;
    if (elapsed >= deviceData.user.dryRunRetryCooldownSec) {
      dryRunCooldownRemainingSec = 0;
      if (waterLevelPercent <= deviceData.user.pumpOnLevel) {
        Serial.println("[DRY RUN] Cooldown elapsed & tank still low -> executing single auto-retry.");
        queueCloudLog("Dry run cooldown complete — starting automatic retry");
        startPump("Dry Run Auto-Retry");
      } else {
        dryRunState = DR_IDLE;
        dryRunRetryCount = 0;
        telemetryDirty = true;
        Serial.println("[DRY RUN] Cooldown elapsed with sufficient water -> skipping auto-retry.");
        queueCloudLog("Dry run auto-retry skipped — sufficient water in tank");
      }
    } else {
      dryRunCooldownRemainingSec = (int)(deviceData.user.dryRunRetryCooldownSec - elapsed);
    }
  }
}

void setSystemMode(SystemMode newMode, const char* source, bool fromCloud = false) {
  if (newMode == currentMode) return;
  currentMode = newMode;
  overrideActive = false;
  if (currentMode == MODE_MANUAL && deviceData.user.autoResumeMinutes > 0) {
    manualModeStartedMs = millis();
    autoResumeRemainingMin = (int)deviceData.user.autoResumeMinutes;
  } else {
    manualModeStartedMs = 0;
    autoResumeRemainingMin = 0;
  }
  saveEEPROM();
  if (fromCloud) {
    lastPushedMode = (uint8_t)currentMode;
  }
  telemetryDirty = true;
  Serial.println("[MODE] Switched -> " + String(currentMode == MODE_AUTO ? "AUTO" : "MANUAL") +
                 " (" + String(source) + ")");
}

void updateAutoResumeTimer() {
  if (currentMode != MODE_MANUAL || deviceData.user.autoResumeMinutes == 0) {
    autoResumeRemainingMin = 0;
    return;
  }
  if (manualModeStartedMs == 0) manualModeStartedMs = millis();
  unsigned long elapsedMin = (millis() - manualModeStartedMs) / 60000UL;
  if (elapsedMin >= (unsigned long)deviceData.user.autoResumeMinutes) {
    setSystemMode(MODE_AUTO, "Auto-Resume Fail-Safe");
    triggerLedFeedback(false, true, false, 900); // 2x Green flash
    queueCloudLog("Auto mode automatically re-enabled after " + String(deviceData.user.autoResumeMinutes) + "m manual timeout");
  } else {
    int rem = (int)(deviceData.user.autoResumeMinutes - elapsedMin);
    if (rem != autoResumeRemainingMin) {
      autoResumeRemainingMin = rem;
    }
  }
}

void startRunTimer(int durationMin, bool respectSensorCut, const char* source) {
  if (faultActive || durationMin <= 0) return;
  durationMin = constrain(durationMin, 1, 240);
  timerDurationSec = (unsigned long)durationMin * 60UL;
  timerStartedMs = millis();
  timerRemainingSec = (int)timerDurationSec;
  timerRespectSensorCut = respectSensorCut;
  timerActive = true;
  activeScheduleSlot = -1;
  if (!pumpRunning) {
    startPump(source);
  }
  if (currentMode == MODE_AUTO) {
    manualOverride = true;
    overrideActive = true;
  }
  telemetryDirty = true;
  Serial.printf("[TIMER] Started for %d min (Sensor autocut: %s)\n", durationMin, respectSensorCut ? "ON" : "OFF");
  queueCloudLog("Motor timer started for " + String(durationMin) + " min");
}

void cancelRunTimer(const char* source) {
  if (!timerActive && !pumpRunning) return;
  timerActive = false;
  timerRemainingSec = 0;
  if (pumpRunning) stopPump(source);
  else telemetryDirty = true;
}

void updateRunTimer() {
  if (!timerActive) return;
  if (!pumpRunning || faultActive) {
    timerActive = false;
    timerRemainingSec = 0;
    telemetryDirty = true;
    return;
  }
  if (timerRespectSensorCut && sensorInitialized && waterLevelPercent >= deviceData.user.pumpOffLevel) {
    stopPump("Timer — Tank Full Autocut");
    return;
  }
  unsigned long elapsedSec = (millis() - timerStartedMs) / 1000UL;
  if (elapsedSec >= timerDurationSec) {
    stopPump("Countdown Timer Complete");
  } else {
    timerRemainingSec = (int)(timerDurationSec - elapsedSec);
  }
}

void updateScheduler() {
  if (millis() - lastScheduleCheckMs < 1000UL) return;
  lastScheduleCheckMs = millis();

  // Check active scheduled run stop condition (Sensor Autocut or Specific End Time)
  if (activeScheduleSlot >= 0 && activeScheduleSlot < FLOSYNC_MAX_SCHEDULES) {
    if (!pumpRunning || faultActive) {
      activeScheduleSlot = -1;
    } else {
      ScheduleSlot& active = scheduleTable.slots[activeScheduleSlot];
      if (active.stopMode == SCHED_STOP_SENSOR && sensorInitialized &&
          waterLevelPercent >= deviceData.user.pumpOffLevel) {
        stopPump("Schedule — Tank Full Autocut");
        return;
      }
    }
  }

  // NTP clock required for wall-clock weekly schedules
  time_t now = time(nullptr);
  if (now < 1600000000) return;

  struct tm* t = localtime(&now);
  int wday = t->tm_wday; // 0=Sun..6=Sat (matches daysMask bit 0..6 directly!)
  int hr   = t->tm_hour;
  int mn   = t->tm_min;
  int32_t minuteKey = (int32_t)wday * 1440 + hr * 60 + mn;

  // 1. Stop active TIME-mode schedule if end time reached
  if (activeScheduleSlot >= 0 && activeScheduleSlot < FLOSYNC_MAX_SCHEDULES) {
    ScheduleSlot& active = scheduleTable.slots[activeScheduleSlot];
    if (active.stopMode == SCHED_STOP_TIME && hr == active.endHour && mn == active.endMin &&
        lastScheduleEndKey != minuteKey) {
      lastScheduleEndKey = minuteKey;
      stopPump("Schedule — End Time Reached");
      return;
    }
  }

  // 2. Trigger any matching enabled schedule once at its exact start minute
  if (faultActive || pumpRunning || timerActive || lastScheduleStartKey == minuteKey) return;

  for (int i = 0; i < FLOSYNC_MAX_SCHEDULES; i++) {
    ScheduleSlot& s = scheduleTable.slots[i];
    if (!s.enabled) continue;
    if ((s.daysMask & (1 << wday)) == 0) continue;
    if (s.startHour == hr && s.startMin == mn) {
      lastScheduleStartKey = minuteKey;
      if (s.stopMode == SCHED_STOP_SENSOR && sensorInitialized &&
          waterLevelPercent >= deviceData.user.pumpOffLevel) {
        Serial.printf("[SCHED] Slot %d skipped — tank already full (%.0f%%).\n", i, waterLevelPercent);
        queueCloudLog("Scheduled fill skipped — tank already full");
        break;
      }
      activeScheduleSlot = i;
      startPump("Weekly Schedule");
      if (currentMode == MODE_AUTO) {
        manualOverride = true;
        overrideActive = true;
      }
      Serial.printf("[SCHED] Slot %d started (%02d:%02d, stop=%s)\n",
                    i, hr, mn, s.stopMode == SCHED_STOP_SENSOR ? "SENSOR" : "TIME");
      break;
    }
  }
}

void updateAutomation() {
  updateAutoResumeTimer();
  updateRunTimer();
  updateScheduler();
  // While Countdown Timer or Weekly Schedule owns the pump, let it handle stop rules
  if (timerActive || activeScheduleSlot >= 0) return;
  if (faultActive || !sensorInitialized || dryRunState == DR_COOLDOWN || currentMode != MODE_AUTO) return;

  if (overrideActive) {
    if (manualOverride && waterLevelPercent >= deviceData.user.pumpOffLevel) {
      stopPump("Tank Full");
      overrideActive = false;
    } else if (!manualOverride && waterLevelPercent <= deviceData.user.pumpOnLevel) {
      overrideActive = false;
    }
    return;
  }

  if (!pumpRunning && waterLevelPercent <= deviceData.user.pumpOnLevel) startPump("Auto Low Level");
  else if (pumpRunning && waterLevelPercent >= deviceData.user.pumpOffLevel) stopPump("Auto Tank Full");
}

void startSmartConfigMode() {
  if (smartConfigActive) return;
  Serial.println("[SMARTCONFIG] Listening for ESP-Touch credentials (2-min timeout)...");
  stopFallbackAP();
  WiFi.mode(WIFI_STA);
  WiFi.beginSmartConfig();
  smartConfigActive = true;
  smartConfigStartedAt = millis();
}

void stopSmartConfigMode(const char* reason) {
  if (!smartConfigActive) return;
  WiFi.stopSmartConfig();
  smartConfigActive = false;
  Serial.println("[SMARTCONFIG] Stopped (" + String(reason) + ")");
  if (strlen(deviceData.wifi.staSsid) > 0) connectHomeWiFi(false);
  else enterFallbackAP();
}

void updateSmartConfig() {
  if (!smartConfigActive) return;
  if (millis() - smartConfigStartedAt >= SMARTCONFIG_TIMEOUT_MS) {
    stopSmartConfigMode("Timeout");
    return;
  }
  if (!WiFi.smartConfigDone()) return;
  Serial.println("[SMARTCONFIG] Credentials received!");
  WiFi.SSID().toCharArray(deviceData.wifi.staSsid, sizeof(deviceData.wifi.staSsid));
  WiFi.psk().toCharArray(deviceData.wifi.staPassword, sizeof(deviceData.wifi.staPassword));
  deviceData.wifi.magic = FLOSYNC_MAGIC;
  deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
  saveEEPROM();
  smartConfigActive = false;
  connectHomeWiFi(false);
}

void IRAM_ATTR onButtonEdgeISR() {
  unsigned long now = millis();
  if (now - isrLastEdgeMs < BUTTON_DEBOUNCE_MS) return;
  bool level = digitalRead(PIN_BUTTON);
  if (level == LOW && !isrButtonPressed) {
    isrLastEdgeMs = now;
    isrButtonPressed = true;
    isrButtonDownMs = now;
    isrLongResetConsumed = false;
  } else if (level == HIGH && isrButtonPressed) {
    isrLastEdgeMs = now;
    isrButtonPressed = false;
    if (!isrLongResetConsumed) {
      isrReleaseHoldMs = now - isrButtonDownMs;
      isrHasReleaseEvent = true;
    }
  }
}

void onRealtimeTicker() {
  updateRelayPulses();
  updateStatusLED();
}

void handleButtonReleaseAction(unsigned long held) {
  if (held >= BUTTON_SMARTCONFIG_MS) {
    // Hold 5s-10s + release -> SmartConfig Wi-Fi pairing
    startSmartConfigMode();
  } else if (held >= BUTTON_MODE_TOGGLE_MS) {
    // Hold 2s-5s + release -> Toggle Auto / Manual mode
    setSystemMode((currentMode == MODE_AUTO) ? MODE_MANUAL : MODE_AUTO, "Hardware Button");
    queueCloudLog("Mode switched to " + String(currentMode == MODE_AUTO ? "AUTO" : "MANUAL") + " (Hardware Button)");
    if (currentMode == MODE_AUTO) triggerLedFeedback(false, true, false, 900);  // 2x Green flash
    else triggerLedFeedback(false, true, true, 900);                            // 2x Cyan flash
  } else {
    // Short press (<2s) -> Cancel SmartConfig OR Manual Override during Sensor Fault OR Clear Fault/Cooldown OR Toggle Pump ON/OFF
    if (smartConfigActive) {
      stopSmartConfigMode("Cancelled by Button");
    } else if (faultActive && faultReason == "SENSOR") {
      // Even during Sensor Fault, allow direct push-button ON/OFF while warning LED stays active
      if (pumpRunning) {
        stopPump("Hardware Button (Sensor Fault)");
        if (currentMode == MODE_AUTO) { manualOverride = false; overrideActive = true; }
      } else {
        startPump("Hardware Button (Sensor Fault)", true);
        if (currentMode == MODE_AUTO) { manualOverride = true; overrideActive = true; }
      }
    } else if (faultActive || dryRunState == DR_COOLDOWN) {
      clearSystemFault("Hardware Button");
    } else if (pumpRunning) {
      stopPump("Hardware Button");
      if (currentMode == MODE_AUTO) { manualOverride = false; overrideActive = true; }
    } else {
      startPump("Hardware Button");
      if (currentMode == MODE_AUTO) { manualOverride = true; overrideActive = true; }
    }
  }
}

void updateButton() {
  unsigned long now = millis();
  bool pinLevel = digitalRead(PIN_BUTTON);

  // EMI / fast-bounce reconciliation: if a release happened inside the 35ms ISR debounce mask, recover it cleanly
  if (isrButtonPressed && pinLevel == HIGH && (now - isrLastEdgeMs >= BUTTON_DEBOUNCE_MS)) {
    unsigned long held = 0;
    bool validTap = false;
    noInterrupts();
    if (isrButtonPressed && digitalRead(PIN_BUTTON) == HIGH) {
      isrButtonPressed = false;
      isrLastEdgeMs = now;
      if (!isrLongResetConsumed) {
        held = now - isrButtonDownMs;
        if (held >= 25) validTap = true; // Ignore <25ms EMI spikes
      }
    }
    interrupts();
    if (validTap) handleButtonReleaseAction(held);
  } else if (!isrButtonPressed && pinLevel == LOW && (now - isrLastEdgeMs >= BUTTON_DEBOUNCE_MS)) {
    noInterrupts();
    if (!isrButtonPressed && digitalRead(PIN_BUTTON) == LOW) {
      isrButtonPressed = true;
      isrButtonDownMs = now;
      isrLastEdgeMs = now;
      isrLongResetConsumed = false;
    }
    interrupts();
  }

  // Consume completed hardware-captured press/release event immediately
  bool hasEvent = false;
  unsigned long heldMs = 0;
  noInterrupts();
  if (isrHasReleaseEvent) {
    hasEvent = true;
    heldMs = isrReleaseHoldMs;
    isrHasReleaseEvent = false;
  }
  interrupts();

  if (hasEvent) {
    handleButtonReleaseAction(heldMs);
    return;
  }

  // Hold >=10s -> Clear saved Home Wi-Fi & immediately launch Offline AP (192.168.4.1)
  if (isrButtonPressed && !isrLongResetConsumed && (now - isrButtonDownMs >= BUTTON_WIFI_RESET_MS)) {
    isrLongResetConsumed = true;
    Serial.println("[BTN] 10s Hold -> Clearing saved Wi-Fi & launching Offline AP...");
    if (smartConfigActive) { WiFi.stopSmartConfig(); smartConfigActive = false; }
    deviceData.wifi.staSsid[0] = '\0';
    deviceData.wifi.staPassword[0] = '\0';
    saveEEPROM();
    WiFi.disconnect();
    enterFallbackAP();
    triggerLedFeedback(true, true, true, 1200); // Rapid White flash confirmation
  }
}

// ==========================================================
// WI-FI (STA-FIRST + OFFLINE AP FALLBACK) & ARDUINO OTA
// ==========================================================

void enterFallbackAP() {
  if (apFallbackActive) return;
  Serial.println("[AP] Starting offline AP: " + String(deviceData.factory.apSsid) + " (192.168.4.1)");
  WiFi.mode(WIFI_AP_STA);
  WiFi.softAPConfig(AP_LOCAL_IP, AP_GATEWAY, AP_SUBNET);
  WiFi.softAP(deviceData.factory.apSsid, deviceData.factory.apPassword);
  apFallbackActive = true;
}

void stopFallbackAP() {
  if (!apFallbackActive) return;
  Serial.println("[AP] Home Wi-Fi restored -> stopping offline AP.");
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  apFallbackActive = false;
}

void initFirebaseIfNeeded() {
  if (firebaseInitialized || WiFi.status() != WL_CONNECTED) return;

  if (String(FIREBASE_AUTH) == "YOUR_FIREBASE_DATABASE_SECRET") {
    Serial.println("[FB][WARN] FIREBASE_AUTH is still placeholder! Set your RTDB secret.");
  }

  configTime(NTP_GMT_OFFSET_SEC, NTP_DST_OFFSET_SEC, "pool.ntp.org", "time.nist.gov");

  if (!fbDataPtr)   fbDataPtr   = new FirebaseData();
  if (!fbConfigPtr) fbConfigPtr = new FirebaseConfig();
  if (!fbAuthPtr)   fbAuthPtr   = new FirebaseAuth();
  if (!fbDataPtr || !fbConfigPtr || !fbAuthPtr) {
    Serial.println("[FB][ERR] Failed to allocate Firebase objects (low RAM).");
    return;
  }

  // CRITICAL: Set BearSSL buffers & timeouts BEFORE Firebase.begin() to prevent
  // `mConnectBasicClient` TLS failures, HTTP -6 payload read timeouts, and heap exhaustion on ESP8266!
  fbData.setBSSLBufferSize(4096, 1024);
  fbData.setResponseSize(4096);

  fbConfig.database_url = FIREBASE_HOST;
  fbConfig.signer.tokens.legacy_token = FIREBASE_AUTH;
  fbConfig.timeout.socketConnection = 4 * 1000;
  fbConfig.timeout.serverResponse = 3 * 1000;
  fbConfig.timeout.wifiReconnect = 10 * 1000;

  Firebase.begin(fbConfigPtr, fbAuthPtr);
  Firebase.reconnectWiFi(true);

  firebaseInitialized = true;
  firebaseBootSynced = false;
  fbBootSyncStep = 0;
  fbPollStep = 0;
  fbBgPollStep = 0;
  remoteWifiScanState = RSCAN_IDLE;
  deviceClaimed = false;
  claimStatusChecked = false;
  unclaimedRegistered = false;
  hasPushedInitialTelemetry = false;
  lastClaimCheckTime = 0;
  lastOwnerVerifyTime = 0;
  lastFbPollTickTime = 0;
  fbBackoffUntilMs = 0;
  Serial.printf("[FB] Initialized (Free heap: %u bytes). Checking claim status...\n", ESP.getFreeHeap());
}

void connectHomeWiFi(bool blockingBoot) {
  if (strlen(deviceData.wifi.staSsid) == 0) {
    Serial.println("[WIFI] No saved Home Wi-Fi -> launching offline AP.");
    enterFallbackAP();
    return;
  }
  if (staScanInProgress) {
    WiFi.scanDelete();
    staScanInProgress = false;
  }
  const char* staPass = (strlen(deviceData.wifi.staPassword) > 0) ? deviceData.wifi.staPassword : nullptr;
  Serial.println("[WIFI] Connecting to: " + String(deviceData.wifi.staSsid) + (staPass ? " (Secured)" : " (Open)"));
  if (!apFallbackActive) WiFi.mode(WIFI_STA);
  else WiFi.mode(WIFI_AP_STA);
  WiFi.setSleepMode(WIFI_NONE_SLEEP);
  WiFi.setAutoReconnect(true);
  WiFi.disconnect(false);
  if (staPass) WiFi.begin(deviceData.wifi.staSsid, staPass);
  else WiFi.begin(deviceData.wifi.staSsid);
  staConnectWaitUntilMs = millis() + STA_CONNECT_WINDOW_MS;

  if (blockingBoot) {
    unsigned long startMs = millis();
    while (WiFi.status() != WL_CONNECTED && (millis() - startMs) < STA_BOOT_TIMEOUT_MS) {
      bool blink = ((millis() / 250) % 2) == 0;
      setLED(false, blink, blink); // Fast Cyan blink while connecting to Home Wi-Fi
      delay(50);
      yield();
    }
    if (WiFi.status() == WL_CONNECTED) {
      Serial.println("[WIFI] Connected! IP: " + WiFi.localIP().toString());
      wasWiFiConnected = true;
      staDisconnectedSince = 0;
      staConnectWaitUntilMs = 0;
      initFirebaseIfNeeded();
    } else {
      Serial.println("[WIFI] Boot connect timed out -> starting offline AP (auto-reconnect active).");
      wasWiFiConnected = false;
      staDisconnectedSince = millis();
      staConnectWaitUntilMs = 0;
      lastStaScanTime = millis();
      enterFallbackAP();
    }
  }
}

void updateWiFiConnectivity() {
  if (smartConfigActive) return;
  unsigned long now = millis();

  // Non-blocking deferred Wi-Fi join triggered from /api/wifi after HTTP 200 finishes flushing
  if (pendingWifiConnect && (long)(now - pendingWifiConnectAtMs) >= 0) {
    pendingWifiConnect = false;
    // Drop SoftAP before associating to eliminate ESP8266 AP/STA channel-hop delays
    if (apFallbackActive) {
      WiFi.softAPdisconnect(true);
      apFallbackActive = false;
    }
    wasWiFiConnected = false;
    staDisconnectedSince = now;
    staScanMissCount = 0;
    lastStaScanTime = now;
    connectHomeWiFi(false);
    return;
  }

  if (WiFi.status() == WL_CONNECTED) {
    if (staScanInProgress) {
      WiFi.scanDelete();
      staScanInProgress = false;
    }
    if (!wasWiFiConnected) {
      wasWiFiConnected = true;
      staDisconnectedSince = 0;
      staConnectWaitUntilMs = 0;
      staScanMissCount = 0;
      Serial.println("[WIFI] Reconnected! IP: " + WiFi.localIP().toString());
      if (apFallbackActive) stopFallbackAP();
      // Immediately clear backoff & force fresh cloud sync upon reconnect
      fbBackoffUntilMs = 0;
      firebaseBootSynced = false;
      fbBootSyncStep = 0;
      remoteWifiScanState = RSCAN_IDLE;
      telemetryDirty = true;
      lastFbPollTickTime = 0;
      initFirebaseIfNeeded();
    } else {
      if (apFallbackActive) stopFallbackAP();
      initFirebaseIfNeeded();
    }
    return;
  }

  // Handle transition from online -> offline
  if (wasWiFiConnected) {
    wasWiFiConnected = false;
    remoteWifiScanState = RSCAN_IDLE;
    staDisconnectedSince = now;
    staConnectWaitUntilMs = 0;
    staScanMissCount = 0;
    // Start looking for the network quickly (after 2s) instead of waiting a full interval
    lastStaScanTime = (now > (STA_SCAN_INTERVAL_MS - 2000)) ? (now - (STA_SCAN_INTERVAL_MS - 2000)) : 0;
    Serial.println("[WIFI] Connection lost — background auto-reconnect enabled.");
  }

  if (staDisconnectedSince == 0) staDisconnectedSince = now;

  // Bring up Offline AP in WIFI_AP_STA mode so background scanning + STA reconnect keep working
  if (!apFallbackActive && (now - staDisconnectedSince >= STA_OFFLINE_AP_DELAY_MS)) {
    enterFallbackAP();
  }

  // Nothing to auto-reconnect to if no Home SSID is stored
  if (strlen(deviceData.wifi.staSsid) == 0) return;

  // Wait for an active association attempt to finish DHCP before scanning again
  if (staConnectWaitUntilMs > 0 && (long)(staConnectWaitUntilMs - now) > 0) return;

  const char* staPass = (strlen(deviceData.wifi.staPassword) > 0) ? deviceData.wifi.staPassword : nullptr;

  // Check results of a running non-blocking background scan
  if (staScanInProgress) {
    int n = WiFi.scanComplete();
    if (n == WIFI_SCAN_RUNNING) return; // Still scanning in background (0ms block)

    staScanInProgress = false;
    lastStaScanTime = now;

    int bestIdx = -1;
    int32_t bestRssi = -999;
    if (n > 0) {
      for (int i = 0; i < n; i++) {
        if (WiFi.SSID(i) == String(deviceData.wifi.staSsid) && WiFi.RSSI(i) > bestRssi) {
          bestRssi = WiFi.RSSI(i);
          bestIdx = i;
        }
      }
    }

    if (bestIdx >= 0) {
      int32_t ch = WiFi.channel(bestIdx);
      uint8_t bssid[6];
      memcpy(bssid, WiFi.BSSID(bestIdx), 6);
      WiFi.scanDelete();
      staScanMissCount = 0;
      Serial.printf("[WIFI] Found '%s' (Ch %d, %d dBm) -> reconnecting...\n",
                    deviceData.wifi.staSsid, (int)ch, (int)bestRssi);
      // Reset stale STA state without dropping SoftAP, then lock directly to channel & BSSID
      WiFi.disconnect(false);
      WiFi.setAutoReconnect(true);
      WiFi.begin(deviceData.wifi.staSsid, staPass, ch, bssid, true);
      staConnectWaitUntilMs = now + STA_CONNECT_WINDOW_MS;
    } else {
      WiFi.scanDelete();
      // Fallback every 3rd scan in case the router uses a hidden SSID
      if (++staScanMissCount >= 3) {
        staScanMissCount = 0;
        Serial.println("[WIFI] Hidden-SSID fallback connect attempt...");
        WiFi.disconnect(false);
        if (staPass) WiFi.begin(deviceData.wifi.staSsid, staPass);
        else WiFi.begin(deviceData.wifi.staSsid);
        staConnectWaitUntilMs = now + STA_CONNECT_WINDOW_MS;
      }
    }
    return;
  }

  // Launch non-blocking background scan
  if (now - lastStaScanTime >= STA_SCAN_INTERVAL_MS) {
    lastStaScanTime = now;
    int res = WiFi.scanNetworks(true, false); // async=true (non-blocking)
    if (res == WIFI_SCAN_RUNNING) {
      staScanInProgress = true;
    } else {
      // If async scan could not start (e.g. radio busy), try direct reconnect
      WiFi.disconnect(false);
      if (staPass) WiFi.begin(deviceData.wifi.staSsid, staPass);
      else WiFi.begin(deviceData.wifi.staSsid);
      staConnectWaitUntilMs = now + STA_CONNECT_WINDOW_MS;
    }
  }
}

void setOtaState(bool enable) {
  if (enable && !otaEnabled) {
    ArduinoOTA.setHostname(deviceData.factory.apSsid);
    ArduinoOTA.onStart([]() { Serial.println("[OTA] Update starting..."); });
    ArduinoOTA.onEnd([]() { Serial.println("[OTA] Update complete."); });
    ArduinoOTA.onError([](ota_error_t e) { Serial.printf("[OTA] Error[%u]\n", e); });
    ArduinoOTA.begin();
    otaEnabled = true;
    Serial.println("[OTA] Enabled.");
  } else if (!enable && otaEnabled) {
    ArduinoOTA.end();
    otaEnabled = false;
    Serial.println("[OTA] Disabled.");
  }
}

// ==========================================================
// FIREBASE SYNC (ZERO-BLOCKING 1-OP-PER-TICK TINY-LEAF ENGINE)
// ==========================================================

bool isFirebasePathMissing() {
  int code = fbData.httpCode();
  if (code == -103 || code == 200 || fbData.dataType() == "null") return true;
  String err = fbData.errorReason();
  if (err.equalsIgnoreCase("path not exist") || err.indexOf("mismatch") >= 0) return true;
  return false;
}

void handleFirebaseFailure(const char* op) {
  int code = fbData.httpCode();
  lastFirebaseError = fbData.errorReason();
  Serial.printf("[FB][ERR] %s failed (HTTP %d): %s\n", op, code, lastFirebaseError.c_str());
  fbData.clear();
  unsigned long backoffMs = (code == -6 || code == -4 || code == -3) ? FB_TRANSIENT_BACKOFF_MS : FB_ERROR_BACKOFF_MS;
  fbBackoffUntilMs = millis() + backoffMs;
}

bool flushPendingCloudLog() {
  if (!deviceClaimed || pendingLogMessage.length() == 0) return false;
  String msg = pendingLogMessage;
  pendingLogMessage = "";

  int slot = (cachedNextLogSlot >= 1 && cachedNextLogSlot <= 10) ? cachedNextLogSlot : 1;
  int nextSlot = (slot % 10) + 1;

  FirebaseJson patch;
  String slotKey = "log_" + String(slot);
  patch.set(slotKey + "/timestamp", getFormattedTimestamp());
  patch.set(slotKey + "/message", msg);
  patch.set("next_log_slot", nextSlot);

  if (Firebase.updateNode(fbData, deviceBasePath + "/logs", patch)) {
    cachedNextLogSlot = nextSlot;
    lastFirebaseError = "";
  } else {
    handleFirebaseFailure("cloudLog");
  }
  return true;
}

void registerUnclaimedDeviceOnce() {
  if (unclaimedRegistered || deviceClaimed) return;
  FirebaseJson info;
  info.set("deviceId", String(deviceData.factory.deviceId));
  info.set("serialNumber", String(deviceData.factory.serialNumber));
  info.set("hardwareRevision", String(deviceData.factory.hardwareRevision));
  info.set("firmwareVersion", String(FIRMWARE_VERSION));
  info.set("apSsid", String(deviceData.factory.apSsid));
  info.set("wifiSsid", String(WiFi.SSID()));
  info.set("status", "unclaimed");
  info.set("connectionTest", "IDLE");
  info.set("registeredAt", getFormattedTimestamp());
  info.set("config/sensorToBottom", (int)deviceData.user.sensorToBottom);
  info.set("config/usableHeight", (int)deviceData.user.usableHeight);
  info.set("config/tankCapacity", (int)deviceData.user.tankCapacityLiters);
  info.set("config/minWaterLevel", (int)deviceData.user.pumpOnLevel);
  info.set("config/maxWaterLevel", (int)deviceData.user.pumpOffLevel);
  info.set("config/dryRunEnabled", deviceData.user.dryRunEnabled);
  info.set("config/dryRunTimeoutSec", (int)deviceData.user.dryRunTimeoutSec);
  info.set("config/dryRunMinRisePct", (int)deviceData.user.dryRunMinRisePct);
  info.set("config/dryRunRetryCooldownSec", (int)deviceData.user.dryRunRetryCooldownSec);
  info.set("config/motorType", String(getMotorTypeString()));

  if (Firebase.updateNode(fbData, unclaimedPath, info)) {
    unclaimedRegistered = true;
    lastUnclaimedPingPollTime = 0;
    lastFirebaseError = "";
    Serial.println("[CLAIM] Registered once at " + unclaimedPath + " (Local-Only mode)");
  } else {
    handleFirebaseFailure("registerUnclaimed");
  }
}

bool pollUnclaimedPing() {
  if (deviceClaimed || !unclaimedRegistered) return false;
  if (millis() - lastUnclaimedPingPollTime < FB_UNCLAIMED_PING_POLL_MS) return false;
  lastUnclaimedPingPollTime = millis();

  if (Firebase.getString(fbData, unclaimedPath + "/connectionTest")) {
    lastFirebaseError = "";
    if (fbData.stringData() == "PING") {
      if (Firebase.setString(fbData, unclaimedPath + "/connectionTest", "PONG")) {
        Serial.println("[CLAIM] Unclaimed PING -> PONG (ready for direct onboarding)");
      }
    }
  } else if (!isFirebasePathMissing()) {
    handleFirebaseFailure("unclaimedPing");
  }
  return true;
}

bool checkDeviceClaimStatus() {
  if (deviceClaimed) return false;
  if (claimStatusChecked && (millis() - lastClaimCheckTime < FB_CLAIM_CHECK_INTERVAL_MS)) return false;
  lastClaimCheckTime = millis();

  if (Firebase.get(fbData, deviceBasePath + "/ownerUid")) {
    lastFirebaseError = "";
    if (fbData.dataType() == "string" && fbData.stringData().length() > 0) {
      deviceClaimed = true;
      claimStatusChecked = true;
      firebaseBootSynced = false;
      fbBootSyncStep = 0;
      hasPushedInitialTelemetry = false;
      lastOwnerVerifyTime = millis();
      Serial.println("[CLAIM] Owner verified (" + fbData.stringData() + ") -> cloud sync active!");
    } else {
      deviceClaimed = false;
      claimStatusChecked = true;
    }
  } else if (isFirebasePathMissing()) {
    lastFirebaseError = "";
    deviceClaimed = false;
    claimStatusChecked = true;
  } else {
    handleFirebaseFailure("claimCheck");
  }
  return true;
}

bool applyConfigFromJson(FirebaseJson& json, const String& prefix) {
  FirebaseJsonData res;
  bool changed = false;
  if (json.get(res, prefix + "sensorToBottom") && res.success) {
    float v = res.to<float>();
    if (v >= 20.0f && v <= 400.0f) { deviceData.user.sensorToBottom = v; changed = true; }
  }
  if (json.get(res, prefix + "usableHeight") && res.success) {
    float v = res.to<float>();
    if (v >= 10.0f && v < deviceData.user.sensorToBottom) { deviceData.user.usableHeight = v; changed = true; }
  }
  if (json.get(res, prefix + "tankCapacity") && res.success) {
    int v = res.to<int>();
    if (v >= 50) { deviceData.user.tankCapacityLiters = (uint16_t)v; changed = true; }
  }
  if (json.get(res, prefix + "minWaterLevel") && res.success) {
    deviceData.user.pumpOnLevel = constrain(res.to<float>(), 0.0f, 95.0f);
    changed = true;
  }
  if (json.get(res, prefix + "maxWaterLevel") && res.success) {
    deviceData.user.pumpOffLevel = constrain(res.to<float>(), 5.0f, 100.0f);
    changed = true;
  }
  if (deviceData.user.pumpOnLevel >= deviceData.user.pumpOffLevel) {
    deviceData.user.pumpOnLevel = DEFAULT_PUMP_ON_LEVEL;
    deviceData.user.pumpOffLevel = DEFAULT_PUMP_OFF_LEVEL;
  }
  if (json.get(res, prefix + "dryRunEnabled") && res.success) {
    deviceData.user.dryRunEnabled = res.to<bool>();
    changed = true;
  }
  if (json.get(res, prefix + "dryRunTimeoutSec") && res.success) {
    deviceData.user.dryRunTimeoutSec = (uint16_t)constrain(res.to<int>(), 15, 1800);
    changed = true;
  }
  if (json.get(res, prefix + "dryRunMinRisePct") && res.success) {
    deviceData.user.dryRunMinRisePct = (uint8_t)constrain(res.to<int>(), 1, 25);
    changed = true;
  }
  if (json.get(res, prefix + "dryRunRetryCooldownSec") && res.success) {
    deviceData.user.dryRunRetryCooldownSec = (uint16_t)constrain(res.to<int>(), 30, 3600);
    changed = true;
  }
  if (json.get(res, prefix + "autoResumeMinutes") && res.success) {
    int mins = constrain(res.to<int>(), 0, 1440);
    deviceData.user.autoResumeMinutes = (uint16_t)mins;
    deviceData.user.autoResumeConfigured = 1;
    if (currentMode == MODE_MANUAL) {
      if (mins > 0) {
        manualModeStartedMs = millis();
        autoResumeRemainingMin = mins;
      } else {
        autoResumeRemainingMin = 0;
      }
      telemetryDirty = true;
    }
    changed = true;
  }
  if (json.get(res, prefix + "motorType") && res.success) {
    String mt = res.to<String>();
    mt.toLowerCase();
    uint8_t newType = (mt == "normal") ? MOTOR_TYPE_VAL_NORMAL : MOTOR_TYPE_VAL_SUBMERSIBLE;
    if (newType != deviceData.user.motorType || deviceData.user.motorTypeConfigured != 1) {
      // Safety: Stop pump cleanly using OLD relay mode before switching motor type!
      if (pumpRunning || startPulseActive) {
        stopPump("Motor Type Switched");
      }
      if (!stopPulseActive) {
        digitalWrite(PIN_START_RELAY, RELAY_OFF);
        digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
      }
      deviceData.user.motorType = newType;
      deviceData.user.motorTypeConfigured = 1;
      Serial.println("[CFG] Motor unit switched -> " + String(isSubmersibleMotor() ? "SUBMERSIBLE (Dual-Relay Pulse)" : "NORMAL MOTOR (IN1 Direct Latch)"));
      changed = true;
    }
  }
  if (changed) saveEEPROM();
  return changed;
}

void pushLocalConfigToFirebase() {
  if (!deviceClaimed || !localConfigDirty) return;
  FirebaseJson cfg;
  cfg.set("sensorToBottom", (int)deviceData.user.sensorToBottom);
  cfg.set("usableHeight", (int)deviceData.user.usableHeight);
  cfg.set("tankCapacity", (int)deviceData.user.tankCapacityLiters);
  cfg.set("minWaterLevel", (int)deviceData.user.pumpOnLevel);
  cfg.set("maxWaterLevel", (int)deviceData.user.pumpOffLevel);
  cfg.set("dryRunEnabled", deviceData.user.dryRunEnabled);
  cfg.set("dryRunTimeoutSec", (int)deviceData.user.dryRunTimeoutSec);
  cfg.set("dryRunMinRisePct", (int)deviceData.user.dryRunMinRisePct);
  cfg.set("dryRunRetryCooldownSec", (int)deviceData.user.dryRunRetryCooldownSec);
  cfg.set("autoResumeMinutes", (int)deviceData.user.autoResumeMinutes);
  cfg.set("motorType", String(getMotorTypeString()));
  if (Firebase.updateNode(fbData, deviceBasePath + "/config", cfg)) {
    localConfigDirty = false;
    Serial.println("[FB] Synced local Web UI config to Firebase.");
  } else {
    handleFirebaseFailure("pushLocalConfig");
  }
}

// Non-blocking 4-step boot sync (1 tiny Firebase op per loop tick)
bool stepClaimedBootSync() {
  if (!deviceClaimed || firebaseBootSynced) return false;

  if (fbBootSyncStep == 0) {
    if (Firebase.getJSON(fbData, deviceBasePath + "/config")) {
      FirebaseJson& cfgJson = fbData.jsonObject();
      if (applyConfigFromJson(cfgJson, "")) {
        Serial.println("[FB] Pulled cloud calibration & Dry Run config.");
      }
      fbData.clear();
      fbBootSyncStep = 1;
    } else if (isFirebasePathMissing()) {
      fbData.clear();
      fbBootSyncStep = 1;
    } else {
      handleFirebaseFailure("bootConfig");
    }
    return true;
  }

  if (fbBootSyncStep == 1) {
    if (Firebase.getJSON(fbData, deviceBasePath + "/schedules")) {
      FirebaseJson& schedJson = fbData.jsonObject();
      FirebaseJsonData sres;
      bool schedUpdated = false;
      for (int i = 0; i < FLOSYNC_MAX_SCHEDULES; i++) {
        String sp = "s" + String(i) + "/";
        if (schedJson.get(sres, sp + "enabled") && sres.success) {
          scheduleTable.slots[i].enabled = sres.to<bool>() ? 1 : 0;
          if (schedJson.get(sres, sp + "daysMask") && sres.success)
            scheduleTable.slots[i].daysMask = (uint8_t)constrain(sres.to<int>(), 0, 127);
          if (schedJson.get(sres, sp + "startHour") && sres.success)
            scheduleTable.slots[i].startHour = (uint8_t)constrain(sres.to<int>(), 0, 23);
          if (schedJson.get(sres, sp + "startMin") && sres.success)
            scheduleTable.slots[i].startMin = (uint8_t)constrain(sres.to<int>(), 0, 59);
          if (schedJson.get(sres, sp + "stopMode") && sres.success)
            scheduleTable.slots[i].stopMode = (sres.to<String>() == "TIME") ? SCHED_STOP_TIME : SCHED_STOP_SENSOR;
          if (schedJson.get(sres, sp + "endHour") && sres.success)
            scheduleTable.slots[i].endHour = (uint8_t)constrain(sres.to<int>(), 0, 23);
          if (schedJson.get(sres, sp + "endMin") && sres.success)
            scheduleTable.slots[i].endMin = (uint8_t)constrain(sres.to<int>(), 0, 59);
          schedUpdated = true;
        }
      }
      fbData.clear();
      if (schedUpdated) {
        saveSchedulesEEPROM();
        Serial.println("[SCHED] Synced weekly schedules from Firebase to EEPROM.");
      }
      fbBootSyncStep = 2;
    } else if (isFirebasePathMissing()) {
      fbData.clear();
      fbBootSyncStep = 2;
    } else {
      handleFirebaseFailure("bootSchedules");
    }
    return true;
  }

  if (fbBootSyncStep == 2) {
    if (Firebase.getInt(fbData, deviceBasePath + "/logs/next_log_slot")) {
      int s = fbData.intData();
      cachedNextLogSlot = (s >= 1 && s <= 10) ? s : 1;
      fbBootSyncStep = 3;
    } else if (isFirebasePathMissing()) {
      cachedNextLogSlot = 1;
      fbBootSyncStep = 3;
    } else {
      handleFirebaseFailure("bootLogSlot");
    }
    return true;
  }

  FirebaseJson meta;
  meta.set("deviceId", String(deviceData.factory.deviceId));
  meta.set("hardwareRevision", String(deviceData.factory.hardwareRevision));
  meta.set("firmwareVersion", String(FIRMWARE_VERSION));
  meta.set("apSsid", String(deviceData.factory.apSsid));
  meta.set("WiFi/ssid", String(WiFi.SSID()));
  meta.set("deviceStatus", "online");
  meta.set("config/autoResumeMinutes", (int)deviceData.user.autoResumeMinutes);
  meta.set("config/motorType", String(getMotorTypeString()));
  meta.set("ota/trigger", false);
  if (bootOtaResultStatus.length() > 0) {
    meta.set("ota/status", bootOtaResultStatus);
  } else {
    meta.set("ota/status", "READY (" + String(FIRMWARE_VERSION) + ")");
  }

  if (Firebase.updateNode(fbData, deviceBasePath, meta)) {
    firebaseBootSynced = true;
    fbBootSyncStep = 4;
    lastFirebaseError = "";
    Serial.println("[FB] Claimed Hub metadata synced.");
    if (bootOtaResultStatus.length() > 0) {
      queueCloudLog("OTA update " + bootOtaResultStatus);
      bootOtaResultStatus = "";
    }
  } else {
    handleFirebaseFailure("syncMetadata");
  }
  return true;
}

bool pushTelemetryToFirebase() {
  if (!deviceClaimed) return false;
  if (!telemetryDirty && hasPushedInitialTelemetry && (millis() - lastTelemetryCheckTime < FB_TELEMETRY_CHECK_MS)) return false;
  lastTelemetryCheckTime = millis();
  telemetryDirty = false;

  int currentLevel = (int)round(waterLevelPercent);
  String currentSensorStatus = (faultActive && faultReason == "SENSOR") ? "Fault" : (sensorInitialized ? "Online" : "Offline");
  String currentDrState = getDryRunStateString();
  uint8_t currentModeVal = (uint8_t)currentMode;

  FirebaseJson delta;
  bool hasChanges = false;
  bool levelMoved = (lastPushedWaterLevel < 0) ||
                    (currentLevel != lastPushedWaterLevel && fabs(waterLevelPercent - (float)lastPushedWaterLevel) >= WATER_LEVEL_HYSTERESIS_PCT);
  bool cooldownMoved = (dryRunState == DR_COOLDOWN && (lastPushedCooldownRemaining <= 0 || abs(dryRunCooldownRemainingSec - lastPushedCooldownRemaining) >= 5 || dryRunCooldownRemainingSec == 0)) ||
                       (dryRunState != DR_COOLDOWN && lastPushedCooldownRemaining != 0);
  bool timerMoved = (timerActive != lastPushedTimerActive) ||
                    (timerActive && (lastPushedTimerRemainingSec <= 0 || abs(timerRemainingSec - lastPushedTimerRemainingSec) >= 5 || timerRemainingSec == 0)) ||
                    (!timerActive && lastPushedTimerRemainingSec != 0);

  if (!hasPushedInitialTelemetry) {
    delta.set("waterLevel", currentLevel);
    delta.set("motState", pumpRunning);
    delta.set("mode", currentMode == MODE_AUTO ? "auto" : "manual");
    delta.set("lastRunDuration", (int)lastRunDurationSec);
    delta.set("sensorStatus", currentSensorStatus);
    delta.set("fault", faultActive);
    delta.set("faultReason", faultReason);
    delta.set("dryRunState", currentDrState);
    delta.set("dryRunCooldownRemaining", dryRunCooldownRemainingSec);
    delta.set("autoResumeRemainingMin", autoResumeRemainingMin);
    delta.set("timer/active", timerActive);
    delta.set("timer/remainingSec", timerRemainingSec);
    delta.set("deviceStatus", "online");
    hasChanges = true;
  } else {
    if (levelMoved) { delta.set("waterLevel", currentLevel); hasChanges = true; }
    if (pumpRunning != lastPushedPumpRunning) { delta.set("motState", pumpRunning); hasChanges = true; }
    if (currentModeVal != lastPushedMode) { delta.set("mode", currentMode == MODE_AUTO ? "auto" : "manual"); hasChanges = true; }
    if (lastRunDurationSec != lastPushedLastRunDuration) { delta.set("lastRunDuration", (int)lastRunDurationSec); hasChanges = true; }
    if (currentSensorStatus != lastPushedSensorStatus) { delta.set("sensorStatus", currentSensorStatus); hasChanges = true; }
    if (faultActive != lastPushedFault) { delta.set("fault", faultActive); hasChanges = true; }
    if (faultReason != lastPushedFaultReason) { delta.set("faultReason", faultReason); hasChanges = true; }
    if (currentDrState != lastPushedDryRunState) { delta.set("dryRunState", currentDrState); hasChanges = true; }
    if (cooldownMoved) { delta.set("dryRunCooldownRemaining", dryRunCooldownRemainingSec); hasChanges = true; }
    if (autoResumeRemainingMin != lastPushedAutoResumeRemainingMin) { delta.set("autoResumeRemainingMin", autoResumeRemainingMin); hasChanges = true; }
    if (timerMoved) {
      delta.set("timer/active", timerActive);
      delta.set("timer/remainingSec", timerRemainingSec);
      hasChanges = true;
    }
  }

  if (!hasChanges) return false;

  if (Firebase.updateNode(fbData, deviceBasePath, delta)) {
    lastFirebaseError = "";
    if (!hasPushedInitialTelemetry || levelMoved) lastPushedWaterLevel = currentLevel;
    lastPushedPumpRunning = pumpRunning;
    lastPushedMode = currentModeVal;
    lastPushedLastRunDuration = lastRunDurationSec;
    lastPushedSensorStatus = currentSensorStatus;
    lastPushedFault = faultActive;
    lastPushedFaultReason = faultReason;
    lastPushedDryRunState = currentDrState;
    if (!hasPushedInitialTelemetry || cooldownMoved) lastPushedCooldownRemaining = dryRunCooldownRemainingSec;
    lastPushedAutoResumeRemainingMin = autoResumeRemainingMin;
    if (!hasPushedInitialTelemetry || timerMoved) {
      lastPushedTimerActive = timerActive;
      lastPushedTimerRemainingSec = timerRemainingSec;
    }
    hasPushedInitialTelemetry = true;
  } else {
    handleFirebaseFailure("pushTelemetry");
  }
  return true;
}

// ==========================================================
// SAFE TWO-STAGE CLEAN-BOOT INTERNET URL OTA UPDATE
// ==========================================================
// Why Two-Stage RTC Clean-Boot OTA?
//  FirebaseESP8266 retains its BearSSL session in heap (~22KB left fragmented),
//  while GitHub / Fastly / Firebase Storage require full 16KB BearSSL RX buffers
//  (they do not support MFLN 2048B fragments).
//  Stage 1: Stop pump safely, clear ota/trigger, store normalized URL in ESP8266
//           RTC user memory (zero flash wear), and reboot cleanly.
//  Stage 2: On fresh boot BEFORE Firebase/WebServer/ArduinoOTA ever start,
//           ESP8266 has ~45KB+ contiguous free heap -> connects Wi-Fi only,
//           downloads & verifies .bin with full 16KB BearSSL RX buffer, flashes,
//           and reboots into the new firmware! RTC flag is cleared BEFORE download
//           so a bad URL or power cut can NEVER cause a boot-loop.

#define RTC_OTA_MAGIC 0x4F544132UL

struct RtcOtaRequest {
  uint32_t magic;
  char url[240];
  uint32_t crc32;
};

static_assert(sizeof(RtcOtaRequest) % 4 == 0 && sizeof(RtcOtaRequest) <= 512,
              "RtcOtaRequest must be 4-byte aligned and <= 512 bytes");

uint32_t calcOtaCrc32(const uint8_t* data, size_t len) {
  uint32_t crc = 0xFFFFFFFFUL;
  for (size_t i = 0; i < len; i++) {
    crc ^= data[i];
    for (int b = 0; b < 8; b++) {
      crc = (crc >> 1) ^ (0xEDB88320UL & (-(int32_t)(crc & 1)));
    }
  }
  return ~crc;
}

String normalizeOtaUrl(const String& rawUrl) {
  String url = rawUrl;
  url.trim();
  // Convert github.com/<owner>/<repo>/raw/... to direct raw.githubusercontent.com
  // to avoid a 302 double-TLS redirect on ESP8266.
  if (url.startsWith("https://github.com/")) {
    int rawRefsIdx = url.indexOf("/raw/refs/heads/");
    if (rawRefsIdx > 0) {
      url = "https://raw.githubusercontent.com/" +
            url.substring(19, rawRefsIdx) + "/" +
            url.substring(rawRefsIdx + 16);
    } else {
      int rawIdx = url.indexOf("/raw/");
      if (rawIdx > 0) {
        url = "https://raw.githubusercontent.com/" +
              url.substring(19, rawIdx) + "/" +
              url.substring(rawIdx + 5);
      }
    }
  }
  return url;
}

// Stage 1: Triggered from Firebase command poller
void performHttpOtaUpdate(const String& rawUrl) {
  // Clear trigger immediately so a failure or power cut can NEVER cause a flash loop
  Firebase.setBool(fbData, deviceBasePath + "/ota/trigger", false);

  String url = normalizeOtaUrl(rawUrl);

  bool isHttps = url.startsWith("https://");
  bool isHttp  = url.startsWith("http://");
  if (!isHttps && !isHttp) {
    Firebase.setString(fbData, deviceBasePath + "/ota/status", "FAILED: URL must start with http:// or https://");
    Serial.println("[OTA-URL] Rejected invalid URL: " + url);
    return;
  }
  if (url.indexOf("github.com/") >= 0 && url.indexOf("/blob/") >= 0) {
    Firebase.setString(fbData, deviceBasePath + "/ota/status", "FAILED: Use GitHub Raw / Release .bin URL, not /blob/ HTML page");
    Serial.println("[OTA-URL] Rejected GitHub HTML /blob/ URL.");
    return;
  }
  if (url.length() >= sizeof(RtcOtaRequest::url)) {
    Firebase.setString(fbData, deviceBasePath + "/ota/status", "FAILED: Firmware URL too long (max 239 chars)");
    Serial.println("[OTA-URL] Rejected overly long URL.");
    return;
  }

  // 1. Safety: stop pump cleanly before rebooting for OTA
  if (pumpRunning || startPulseActive) {
    Serial.println("[OTA-URL] Stopping pump cleanly before firmware update...");
    stopPump("Pre-OTA Safety");
    while (stopPulseActive) {
      updateRelayPulses();
      delay(20);
      yield();
    }
  }
  saveEEPROM();

  // 2. Notify app & persist pending OTA URL into RTC user memory (survives ESP.restart())
  Firebase.setString(fbData, deviceBasePath + "/ota/status", "DOWNLOADING (Clean-Boot OTA)");
  Serial.println("[OTA-URL] Queuing Clean-Boot OTA for URL: " + url);

  RtcOtaRequest req;
  memset(&req, 0, sizeof(req));
  req.magic = RTC_OTA_MAGIC;
  url.toCharArray(req.url, sizeof(req.url));
  req.crc32 = calcOtaCrc32((const uint8_t*)&req, sizeof(RtcOtaRequest) - sizeof(uint32_t));

  if (!ESP.rtcUserMemoryWrite(0, (uint32_t*)&req, sizeof(req))) {
    Firebase.setString(fbData, deviceBasePath + "/ota/status", "FAILED: Could not write RTC OTA request");
    Serial.println("[OTA-URL] RTC memory write failed.");
    return;
  }

  Serial.println("[OTA-URL] Rebooting into clean ~45KB heap mode to flash safely...");
  Serial.flush();
  delay(250);
  ESP.restart();
}

// Stage 2: Runs at very start of setup() BEFORE WebServer, ArduinoOTA, or Firebase init!
void runPendingCleanBootOta() {
  RtcOtaRequest req;
  memset(&req, 0, sizeof(req));
  if (!ESP.rtcUserMemoryRead(0, (uint32_t*)&req, sizeof(req))) return;
  if (req.magic != RTC_OTA_MAGIC) return;

  uint32_t expectedCrc = calcOtaCrc32((const uint8_t*)&req, sizeof(RtcOtaRequest) - sizeof(uint32_t));
  if (req.crc32 != expectedCrc) return;

  String otaUrl = String(req.url);
  otaUrl.trim();

  // Wipe RTC request IMMEDIATELY before touching Wi-Fi or flash (100% boot-loop proof!)
  memset(&req, 0, sizeof(req));
  ESP.rtcUserMemoryWrite(0, (uint32_t*)&req, sizeof(req));

  if (otaUrl.length() == 0 || strlen(deviceData.wifi.staSsid) == 0) {
    bootOtaResultStatus = "FAILED: Missing URL or Wi-Fi credentials for clean-boot OTA";
    Serial.println("[OTA-BOOT] " + bootOtaResultStatus);
    return;
  }

  Serial.println("[OTA-BOOT] Clean-Boot OTA mode active! Connecting Wi-Fi only...");
  WiFi.persistent(false);
  WiFi.mode(WIFI_STA);
  const char* otaPass = (strlen(deviceData.wifi.staPassword) > 0) ? deviceData.wifi.staPassword : nullptr;
  if (otaPass) WiFi.begin(deviceData.wifi.staSsid, otaPass);
  else WiFi.begin(deviceData.wifi.staSsid);

  unsigned long startMs = millis();
  while (WiFi.status() != WL_CONNECTED && (millis() - startMs) < 15000UL) {
    bool pulse = ((millis() / 200) % 2) == 0;
    setLED(false, false, pulse); // Fast Blue blink while joining Wi-Fi for OTA
    delay(50);
    yield();
  }

  if (WiFi.status() != WL_CONNECTED) {
    bootOtaResultStatus = "FAILED: Wi-Fi connect timeout during clean-boot OTA";
    Serial.println("[OTA-BOOT] " + bootOtaResultStatus);
    return;
  }

  // Temporarily release the 1KB EEPROM RAM sector buffer during TLS download
  EEPROM.end();
  WiFi.setSleepMode(WIFI_NONE_SLEEP);
  delay(50);
  yield();

  Serial.println("[OTA-BOOT] Wi-Fi ready (" + WiFi.localIP().toString() + ")");
  Serial.println("[OTA-BOOT] Downloading: " + otaUrl);
  Serial.printf("[OTA-BOOT] Free heap: %u B | Max block: %u B | Free sketch: %u B\n",
                ESP.getFreeHeap(), ESP.getMaxFreeBlockSize(), ESP.getFreeSketchSpace());

  ESPhttpUpdate.setFollowRedirects(HTTPC_FORCE_FOLLOW_REDIRECTS);
  ESPhttpUpdate.rebootOnUpdate(false);
  ESPhttpUpdate.onProgress([](int cur, int total) {
    static int lastPct = -1;
    int pct = (total > 0) ? (cur * 100) / total : 0;
    if (pct != lastPct && (pct % 10 == 0)) {
      lastPct = pct;
      Serial.printf("[OTA-BOOT] Flashing... %d%% (%d / %d B)\n", pct, cur, total);
    }
    bool pulse = ((millis() / 120) % 2) == 0;
    setLED(pulse, false, true); // Magenta/Blue shimmer while writing flash
  });

  t_httpUpdate_return ret;
  if (otaUrl.startsWith("https://")) {
    // Do NOT call probeMaxFragmentLength() when we already have >= 28KB contiguous heap:
    // probing fragments ~7.5KB of heap right before BearSSL allocates its RX buffer!
    // GitHub / Fastly CDN sends full 16KB TLS binary records without MFLN.
    uint32_t maxBlock = ESP.getMaxFreeBlockSize();
    uint16_t rxBuf = (maxBlock >= 28000) ? 16384 : ((maxBlock >= 22000) ? 8192 : 4096);
    Serial.printf("[OTA-BOOT] BearSSL direct connect (Max block: %u B -> RX=%u B, TX=512 B)\n",
                  maxBlock, rxBuf);

    BearSSL::WiFiClientSecure secureClient;
    secureClient.setInsecure();
    secureClient.setBufferSizes(rxBuf, 512);
    secureClient.setTimeout(25000);
    ret = ESPhttpUpdate.update(secureClient, otaUrl);
  } else {
    WiFiClient plainClient;
    plainClient.setTimeout(20000);
    ret = ESPhttpUpdate.update(plainClient, otaUrl);
  }

  if (ret == HTTP_UPDATE_OK) {
    Serial.println("[OTA-BOOT] Verified & flashed cleanly! Rebooting into new firmware...");
    setLED(false, true, false); // Solid Green success
    delay(400);
    ESP.restart();
    return;
  }

  // Restore EEPROM buffer so normal Hub operation continues smoothly
  EEPROM.begin(FLOSYNC_EEPROM_SIZE);

  bootOtaResultStatus = (ret == HTTP_UPDATE_NO_UPDATES)
      ? "NO_UPDATES"
      : ("FAILED (" + String(ESPhttpUpdate.getLastError()) + "): " + ESPhttpUpdate.getLastErrorString());
  Serial.println("[OTA-BOOT] " + bootOtaResultStatus);
  Serial.println("[OTA-BOOT] Continuing normal boot with existing firmware intact.");
}

// ==========================================================
// TINY-LEAF REAL-TIME COMMAND POLLERS (NEVER READS ROOT NODE!)
// ==========================================================
// Why? /devices/<serial> grows unboundedly with analytics_sessions, logs, and Network.
// Reading only 5-70 byte leaves over the persistent BearSSL keep-alive socket eliminates
// HTTP -6 payload read timeouts permanently while delivering <0.5s PING/PONG & motor sync.

void pollLeafMotState() {
  if (!Firebase.getBool(fbData, deviceBasePath + "/motState")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("motState");
    return;
  }
  lastFirebaseError = "";
  bool desiredMotor = fbData.boolData();
  if (desiredMotor != lastPushedPumpRunning) {
    if (desiredMotor && !pumpRunning) {
      if (!faultActive) {
        startPump("App Command");
        if (currentMode == MODE_AUTO) { manualOverride = true; overrideActive = true; }
        lastPushedPumpRunning = true;
      } else {
        // Blocked by active fault -> snap App switch back to OFF immediately
        Firebase.setBool(fbData, deviceBasePath + "/motState", false);
        lastPushedPumpRunning = false;
      }
    } else if (!desiredMotor && pumpRunning) {
      stopPump("App Command");
      if (currentMode == MODE_AUTO) { manualOverride = false; overrideActive = true; }
      lastPushedPumpRunning = false;
    } else {
      lastPushedPumpRunning = pumpRunning;
    }
  }
}

void pollLeafConnectionTest() {
  if (!Firebase.getString(fbData, deviceBasePath + "/connectionTest")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("ping");
    return;
  }
  lastFirebaseError = "";
  if (fbData.stringData() == "PING") {
    if (!Firebase.setString(fbData, deviceBasePath + "/connectionTest", "PONG")) {
      handleFirebaseFailure("pong");
    }
  }
}

void pollLeafMode() {
  if (!Firebase.getString(fbData, deviceBasePath + "/mode")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("mode");
    return;
  }
  lastFirebaseError = "";
  String m = fbData.stringData();
  if (m == "auto" || m == "manual") {
    SystemMode desired = (m == "auto") ? MODE_AUTO : MODE_MANUAL;
    if ((uint8_t)desired != lastPushedMode && desired != currentMode) {
      setSystemMode(desired, "Android App", true);
    }
  }
}

void pollLeafTimerCommand() {
  if (!Firebase.getString(fbData, deviceBasePath + "/timer/command")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("timerCmd");
    return;
  }
  lastFirebaseError = "";
  String cmd = fbData.stringData();
  if (cmd == "START") {
    int durMin = 15;
    bool respectCut = true;
    if (Firebase.getJSON(fbData, deviceBasePath + "/timer")) {
      FirebaseJson& tJson = fbData.jsonObject();
      FirebaseJsonData tres;
      if (tJson.get(tres, "durationMin") && tres.success) durMin = tres.to<int>();
      if (tJson.get(tres, "respectSensorCut") && tres.success) respectCut = tres.to<bool>();
      fbData.clear();
    }
    Firebase.setString(fbData, deviceBasePath + "/timer/command", "IDLE");
    startRunTimer(durMin, respectCut, "App Countdown Timer");
  } else if (cmd == "CANCEL") {
    Firebase.setString(fbData, deviceBasePath + "/timer/command", "IDLE");
    cancelRunTimer("App Timer Cancelled");
  }
}

void pollLeafClearFault() {
  if (!Firebase.getBool(fbData, deviceBasePath + "/clearFault")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("clearFault");
    return;
  }
  lastFirebaseError = "";
  if (fbData.boolData()) {
    clearSystemFault("Android App");
    Firebase.setBool(fbData, deviceBasePath + "/clearFault", false);
  }
}

void pollLeafConfigUpdate() {
  if (!Firebase.getString(fbData, deviceBasePath + "/config/update")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("cfgFlag");
    return;
  }
  lastFirebaseError = "";
  if (fbData.stringData() == "save") {
    Serial.println("[FB] Applying calibration & Dry Run config from App...");
    if (Firebase.getJSON(fbData, deviceBasePath + "/config")) {
      FirebaseJson& cfgJson = fbData.jsonObject();
      applyConfigFromJson(cfgJson, "");
      fbData.clear();
      Firebase.setString(fbData, deviceBasePath + "/config/update", "saved");
      queueCloudLog("Calibration & Dry Run settings synced to Hub EEPROM");
    } else {
      handleFirebaseFailure("fetchConfig");
    }
  }
}

void pollLeafSchedulesUpdate() {
  if (!Firebase.getString(fbData, deviceBasePath + "/schedules/update")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("schedFlag");
    return;
  }
  lastFirebaseError = "";
  if (fbData.stringData() == "save") {
    Serial.println("[SCHED] Applying weekly schedules from App...");
    if (Firebase.getJSON(fbData, deviceBasePath + "/schedules")) {
      FirebaseJson& schedJson = fbData.jsonObject();
      FirebaseJsonData res;
      for (int i = 0; i < FLOSYNC_MAX_SCHEDULES; i++) {
        String sp = "s" + String(i) + "/";
        if (schedJson.get(res, sp + "enabled") && res.success) {
          scheduleTable.slots[i].enabled = res.to<bool>() ? 1 : 0;
          if (schedJson.get(res, sp + "daysMask") && res.success)
            scheduleTable.slots[i].daysMask = (uint8_t)constrain(res.to<int>(), 0, 127);
          if (schedJson.get(res, sp + "startHour") && res.success)
            scheduleTable.slots[i].startHour = (uint8_t)constrain(res.to<int>(), 0, 23);
          if (schedJson.get(res, sp + "startMin") && res.success)
            scheduleTable.slots[i].startMin = (uint8_t)constrain(res.to<int>(), 0, 59);
          if (schedJson.get(res, sp + "stopMode") && res.success)
            scheduleTable.slots[i].stopMode = (res.to<String>() == "TIME") ? SCHED_STOP_TIME : SCHED_STOP_SENSOR;
          if (schedJson.get(res, sp + "endHour") && res.success)
            scheduleTable.slots[i].endHour = (uint8_t)constrain(res.to<int>(), 0, 23);
          if (schedJson.get(res, sp + "endMin") && res.success)
            scheduleTable.slots[i].endMin = (uint8_t)constrain(res.to<int>(), 0, 59);
        } else {
          scheduleTable.slots[i].enabled = 0;
        }
      }
      fbData.clear();
      saveSchedulesEEPROM();
      Firebase.setString(fbData, deviceBasePath + "/schedules/update", "saved");
      queueCloudLog("Weekly schedules saved to Hub EEPROM");
    } else {
      handleFirebaseFailure("fetchSchedules");
    }
  }
}

void pollLeafWifiRefresh() {
  if (remoteWifiScanState != RSCAN_IDLE) return;
  if (!Firebase.getString(fbData, deviceBasePath + "/refresh")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("refresh");
    return;
  }
  lastFirebaseError = "";
  if (fbData.stringData() == "Refreshing") {
    Firebase.setString(fbData, deviceBasePath + "/refresh", "Scanning");
    WiFi.scanDelete();
    int res = WiFi.scanNetworks(true, false); // 100% non-blocking async scan
    remoteWifiScanState = (res == WIFI_SCAN_RUNNING) ? RSCAN_SCANNING : RSCAN_SET_IDLE;
  }
}

bool stepRemoteWifiScan() {
  if (remoteWifiScanState == RSCAN_IDLE) return false;
  if (remoteWifiScanState == RSCAN_SCANNING) {
    int n = WiFi.scanComplete();
    if (n == WIFI_SCAN_RUNNING) return false; // Still scanning in background (0ms block)
    remoteWifiScanState = (n >= 0) ? RSCAN_UPLOAD_NET : RSCAN_SET_IDLE;
    return false;
  }
  if (remoteWifiScanState == RSCAN_UPLOAD_NET) {
    int n = min((int)WiFi.scanComplete(), 15);
    FirebaseJson netJson;
    for (int i = 0; i < n; i++) netJson.set(String(i), WiFi.SSID(i));
    WiFi.scanDelete();
    if (!Firebase.setJSON(fbData, deviceBasePath + "/Network", netJson)) {
      handleFirebaseFailure("uploadNet");
    }
    fbData.clear();
    remoteWifiScanState = RSCAN_SET_IDLE;
    return true;
  }
  if (remoteWifiScanState == RSCAN_SET_IDLE) {
    if (!Firebase.setString(fbData, deviceBasePath + "/refresh", "Idle")) {
      handleFirebaseFailure("refreshIdle");
    }
    remoteWifiScanState = RSCAN_IDLE;
    return true;
  }
  return false;
}

void pollLeafWifiCredentials() {
  if (!Firebase.getJSON(fbData, deviceBasePath + "/WiFi")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("wifiCfg");
    return;
  }
  lastFirebaseError = "";
  FirebaseJson& wJson = fbData.jsonObject();
  FirebaseJsonData wres;
  String cloudSsid = (wJson.get(wres, "ssid") && wres.success) ? wres.to<String>() : "";
  String cloudPass = (wJson.get(wres, "password") && wres.success) ? wres.to<String>() : "";
  bool cloudForceUpdate = (wJson.get(wres, "update") && wres.success) ? wres.to<bool>() : false;
  fbData.clear();

  if (cloudSsid.length() > 0 && (cloudSsid != String(deviceData.wifi.staSsid) || cloudForceUpdate)) {
    if (cloudForceUpdate) {
      Firebase.setBool(fbData, deviceBasePath + "/WiFi/update", false);
    }
    cloudSsid.toCharArray(deviceData.wifi.staSsid, sizeof(deviceData.wifi.staSsid));
    cloudPass.toCharArray(deviceData.wifi.staPassword, sizeof(deviceData.wifi.staPassword));
    saveEEPROM();
    pendingWifiConnect = true;
    pendingWifiConnectAtMs = millis() + 250;
  }
}

void pollLeafOtaTrigger() {
  if (!Firebase.getBool(fbData, deviceBasePath + "/ota/trigger")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("otaTrig");
    return;
  }
  lastFirebaseError = "";
  if (fbData.boolData()) {
    String otaUrl = "";
    if (Firebase.getString(fbData, deviceBasePath + "/ota/url")) {
      otaUrl = fbData.stringData();
    }
    performHttpOtaUpdate(otaUrl);
  }
}

void pollLeafOtaEnabled() {
  if (!Firebase.getBool(fbData, deviceBasePath + "/otaEnabled")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("otaEn");
    return;
  }
  lastFirebaseError = "";
  setOtaState(fbData.boolData());
}

void pollLeafReset() {
  if (!Firebase.getString(fbData, deviceBasePath + "/reset")) {
    if (!isFirebasePathMissing()) handleFirebaseFailure("reset");
    return;
  }
  lastFirebaseError = "";
  if (fbData.stringData() == "True") {
    Firebase.setString(fbData, deviceBasePath + "/reset", "False");
    saveEEPROM();
    pendingReboot = true;
    pendingRebootAtMs = millis() + 300;
  }
}

void verifyDeviceStillClaimed() {
  lastOwnerVerifyTime = millis();
  if (Firebase.get(fbData, deviceBasePath + "/ownerUid")) {
    lastFirebaseError = "";
    if (fbData.dataType() != "string" || fbData.stringData().length() == 0) {
      Serial.println("[CLAIM] Owner cleared -> returning to Local-Only mode.");
      deviceClaimed = false;
      claimStatusChecked = false;
      unclaimedRegistered = false;
      firebaseBootSynced = false;
      fbBootSyncStep = 0;
      hasPushedInitialTelemetry = false;
    }
  } else if (isFirebasePathMissing()) {
    Serial.println("[CLAIM] Device removed from /devices -> returning to Local-Only mode.");
    deviceClaimed = false;
    claimStatusChecked = false;
    unclaimedRegistered = false;
    firebaseBootSynced = false;
    fbBootSyncStep = 0;
    hasPushedInitialTelemetry = false;
    lastFirebaseError = "";
  } else {
    handleFirebaseFailure("verifyOwner");
  }
}

void runNextBackgroundLeafPoll() {
  uint8_t slot = fbBgPollStep;
  fbBgPollStep = (fbBgPollStep + 1) % 9;
  switch (slot) {
    case 0: pollLeafTimerCommand();    break;
    case 1: pollLeafClearFault();      break;
    case 2: pollLeafConfigUpdate();    break;
    case 3: pollLeafSchedulesUpdate(); break;
    case 4: pollLeafWifiRefresh();     break;
    case 5: pollLeafWifiCredentials(); break;
    case 6: pollLeafOtaTrigger();      break;
    case 7: pollLeafReset();           break;
    case 8: pollLeafOtaEnabled();      break;
  }
}

void updateFirebase() {
  // Yield 100% of CPU immediately during active relay pulse OR whenever user is pressing/releasing physical button!
  if (startPulseActive || stopPulseActive || isrButtonPressed || isrHasReleaseEvent) return;
  if (!firebaseInitialized || !fbDataPtr || WiFi.status() != WL_CONNECTED || !Firebase.ready()) return;
  if (millis() < fbBackoffUntilMs) return;

  // Priority 0: Push urgent local state changes IMMEDIATELY (0ms cooperative wait!) so App sees button presses in ~150ms
  if (deviceClaimed && firebaseBootSynced) {
    if (localConfigDirty) {
      pushLocalConfigToFirebase();
      lastFbPollTickTime = millis();
      return;
    }
    if (telemetryDirty) {
      if (pushTelemetryToFirebase()) {
        lastFbPollTickTime = millis();
        return;
      }
    }
  }

  // Enforce a guaranteed local-CPU breathing gap AFTER the previous Firebase op finished
  // so loop() runs thousands of iterations for button, sensor, relays, LED & WebServer between every HTTPS op!
  if (millis() - lastFbPollTickTime < FB_COOP_GAP_MS) return;

  // STRICT 1-OP-PER-TICK RULE: Execute at most ONE tiny Firebase op per loop() pass
  if (!deviceClaimed) {
    if (checkDeviceClaimStatus()) { lastFbPollTickTime = millis(); return; }
    if (!unclaimedRegistered) { registerUnclaimedDeviceOnce(); lastFbPollTickTime = millis(); return; }
    if (pollUnclaimedPing()) { lastFbPollTickTime = millis(); return; }
    return;
  }

  // 1. Non-blocking 4-step boot sync (1 op/tick)
  if (!firebaseBootSynced) {
    stepClaimedBootSync();
    lastFbPollTickTime = millis();
    return;
  }

  // 2. Periodic delta telemetry, async Wi-Fi scan upload, & single-PATCH cloud log
  if (pushTelemetryToFirebase()) { lastFbPollTickTime = millis(); return; }
  if (stepRemoteWifiScan()) { lastFbPollTickTime = millis(); return; }
  if (flushPendingCloudLog()) { lastFbPollTickTime = millis(); return; }

  // 3. Periodic claim verification (every 15s, 1 tiny op)
  if (millis() - lastOwnerVerifyTime >= FB_OWNER_VERIFY_INTERVAL_MS) {
    verifyDeviceStillClaimed();
    lastFbPollTickTime = millis();
    return;
  }

  // 4. Priority 1: Near-real-time tiny-leaf polling ring (1 tiny 5-70B GET per tick)
  uint8_t step = fbPollStep;
  fbPollStep = (fbPollStep + 1) % 8;
  switch (step) {
    case 0: pollLeafMotState();       break; // ~0.7-0.8s motor response
    case 1: pollLeafConnectionTest(); break; // ~0.7-0.8s PING -> PONG response
    case 2: pollLeafMode();           break; // ~1.5s Auto/Manual response
    case 3: runNextBackgroundLeafPoll(); break;
    case 4: pollLeafMotState();       break;
    case 5: pollLeafConnectionTest(); break;
    case 6: runNextBackgroundLeafPoll(); break;
    case 7: runNextBackgroundLeafPoll(); break;
  }
  // Stamp AFTER completion so the next op always leaves a full FB_COOP_GAP_MS breathing window!
  lastFbPollTickTime = millis();
}

// ==========================================================
// FULL LOCAL WEB DASHBOARD (192.168.4.1 & LAN IP)
// ==========================================================

const char LOCAL_HTML[] PROGMEM = R"rawliteral(
<!DOCTYPE html><html lang="en"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>FloSync Local Hub</title>
<style>
:root{--bg:#f2f7fc;--card:#fff;--text:#0f172a;--muted:#64748b;--pri:#00658e;--err:#ba1a1a;--ok:#0d7a4e;--line:#dbe4ee}
*{box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif}
body{margin:0;background:var(--bg);color:var(--text);padding:14px}
.wrap{max-width:460px;margin:0 auto;display:grid;gap:14px}
.card{background:var(--card);border:1px solid var(--line);border-radius:20px;padding:16px;box-shadow:0 4px 16px rgba(15,23,42,.05)}
.brand{display:flex;align-items:center;gap:12px}
.logo{width:46px;height:46px;border-radius:14px;background:linear-gradient(145deg,#1cc5dc,#168bd2,#0752b8);display:flex;align-items:center;justify-content:center;flex-shrink:0}
h1{margin:0;font-size:24px;background:linear-gradient(90deg,#20c9df,#2394e8,#1458d4);-webkit-background-clip:text;-webkit-text-fill-color:transparent}
.sub{font-size:12px;color:var(--muted)}
.pills{display:flex;flex-wrap:wrap;gap:6px;margin-top:10px}
.pill{font-size:11px;font-weight:700;padding:4px 10px;border-radius:99px;background:#e6f1f8;color:#004d6d}
.pill.ok{background:#d7f5e8;color:#065f3d}.pill.err{background:#ffdad6;color:#7f1d1d}
.barWrap{height:16px;background:#e2edf5;border-radius:99px;overflow:hidden;margin:10px 0}
.bar{height:100%;width:0%;background:linear-gradient(90deg,#1cc5dc,#168bd2,#0752b8);transition:width .4s ease}
.level{font-size:44px;font-weight:800;text-align:center;margin:4px 0}
.meta{display:flex;justify-content:space-between;font-size:13px;color:var(--muted);gap:8px}
.row{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:12px}
button{border:none;border-radius:14px;padding:12px;font-size:14px;font-weight:700;cursor:pointer}
.btn-pri{background:var(--pri);color:#fff}.btn-err{background:var(--err);color:#fff}.btn-sec{background:#e2edf5;color:var(--text)}
.alert{background:#ffdad6;color:#410002;padding:14px;border-radius:16px;display:none;font-size:13px;font-weight:600}
label{display:block;font-size:12px;color:var(--muted);margin-top:10px}
input,select{width:100%;padding:10px;border:1px solid var(--line);border-radius:10px;margin-top:4px;font-size:14px;background:#fff}
.chk{display:flex;align-items:center;gap:8px;margin-top:12px;font-size:13px;color:var(--text)}
.chk input{width:auto;margin:0}
.kv{display:flex;justify-content:space-between;padding:6px 0;border-bottom:1px solid #eef3f8;font-size:13px}
.kv:last-child{border:none}
</style></head><body><div class="wrap">
<div class="card">
  <div class="brand">
    <div class="logo"><svg viewBox="0 0 48 48" width="30" height="30"><g fill="none" stroke="white" stroke-width="2.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 14 Q24 3 36 14"/><path d="M16.5 19 Q24 12 31.5 19"/><path d="M24 20.5 C21 26 15 31 15 36 A9 9 0 0 0 33 36 C33 31 27 26 24 20.5Z"/></g></svg></div>
    <div><h1>FloSync</h1><div class="sub" id="devMeta">Connecting...</div></div>
  </div>
  <div class="pills">
    <span class="pill" id="pClaim">Checking...</span>
    <span class="pill" id="pSensor">Sensor: --</span>
    <span class="pill" id="pDr">Dry-Run: IDLE</span>
  </div>
</div>

<div class="alert" id="faultBox"><div id="faultText"></div><button class="btn-err" style="width:100%;margin-top:8px" onclick="post('/api/clearfault')">Clear Fault / Cooldown</button></div>

<div class="card">
  <div class="meta"><span id="modeLbl">Mode: AUTO</span><span id="pumpLbl">Pump: OFF</span></div>
  <div class="level" id="lvl">--%</div>
  <div class="barWrap"><div class="bar" id="lvlBar"></div></div>
  <div class="meta"><span id="volLbl">Est. -- L</span><span id="distLbl">Dist: -- cm</span></div>
  <div class="row">
    <button class="btn-pri" onclick="post('/api/start')">Start Pump</button>
    <button class="btn-err" onclick="post('/api/stop')">Stop Pump</button>
    <button class="btn-sec" onclick="post('/api/mode?set=auto')">Auto Mode</button>
    <button class="btn-sec" onclick="post('/api/mode?set=manual')">Manual Mode</button>
  </div>
</div>

<div class="card">
  <strong>Home Wi-Fi Setup (Cloud Sync)</strong>
  <div class="row" style="margin-top:8px">
    <button class="btn-sec" onclick="scanWifi()">Scan Networks</button>
    <button class="btn-sec" onclick="clearWifi()">Forget Wi-Fi</button>
  </div>
  <label>Detected Networks<select id="wList" onchange="if(this.value)document.getElementById('wSsid').value=this.value"><option value="">-- Tap Scan Networks --</option></select></label>
  <label>Home Wi-Fi SSID (2.4 GHz)<input id="wSsid" placeholder="Enter Wi-Fi name"></label>
  <label>Wi-Fi Password<input id="wPass" type="password" placeholder="Enter password"></label>
  <button class="btn-pri" style="width:100%;margin-top:12px" onclick="saveWifi()">Save &amp; Connect Wi-Fi</button>
</div>

<div class="card">
  <strong>Calibration &amp; Dry Run Protection</strong>
  <label>Device PIN<input id="pin" type="password" placeholder="6-digit factory PIN"></label>
  <div class="row">
    <label>Sensor to Bottom (cm)<input id="sBot" type="number"></label>
    <label>Usable Height (cm)<input id="uHgt" type="number"></label>
  </div>
  <div class="row">
    <label>Tank Capacity (L)<input id="tCap" type="number"></label>
    <label>Auto ON / OFF (%)<div style="display:flex;gap:6px"><input id="pOn" type="number" placeholder="30"><input id="pOff" type="number" placeholder="90"></div></label>
  </div>
  <label class="chk"><input id="drEn" type="checkbox"> Enable Dry Run Protection (1x Auto-Retry)</label>
  <div class="row">
    <label>Check Window (sec)<input id="drSec" type="number"></label>
    <label>Min Rise (%)<input id="drRise" type="number"></label>
  </div>
  <label>Retry Cooldown (sec)<input id="drCool" type="number"></label>
  <button class="btn-pri" style="width:100%;margin-top:12px" onclick="saveCfg()">Save Configuration</button>
</div>

<div class="card">
  <strong>Hub Diagnostics</strong>
  <div class="kv"><span>Device ID</span><strong id="dId">--</strong></div>
  <div class="kv"><span>Firmware / HW</span><strong id="dFw">--</strong></div>
  <div class="kv"><span>Pump Starts / Runtime</span><strong id="dStats">--</strong></div>
  <div class="kv"><span>Firebase Status</span><strong id="dFb">--</strong></div>
  <div class="kv"><span>Free Heap</span><strong id="dHeap">--</strong></div>
  <button class="btn-sec" style="width:100%;margin-top:10px" onclick="rebootHub()">Reboot Hub (Requires PIN)</button>
</div>
</div>
<script>
async function post(u){await fetch(u,{method:'POST'});setTimeout(refresh,250);}
async function loadCfg(){
  const c=await(await fetch('/api/config')).json();
  document.getElementById('sBot').value=c.sb;document.getElementById('uHgt').value=c.uh;
  document.getElementById('tCap').value=c.cap;document.getElementById('pOn').value=c.on;
  document.getElementById('pOff').value=c.off;document.getElementById('drEn').checked=c.dre;
  document.getElementById('drSec').value=c.drt;document.getElementById('drRise').value=c.drr;
  document.getElementById('drCool').value=c.drc;
}
async function refresh(){
  try{
    const d=await(await fetch('/api/status')).json();
    document.getElementById('devMeta').textContent=d.serial+' • '+d.wifi+' ('+d.ip+')';
    const pct=Math.round(d.level);
    document.getElementById('lvl').textContent=pct+'%';
    document.getElementById('lvlBar').style.width=pct+'%';
    document.getElementById('volLbl').textContent='Est. '+Math.round(pct*d.cap/100)+' / '+d.cap+' L';
    document.getElementById('distLbl').textContent='Dist: '+d.dist.toFixed(1)+' cm';
    document.getElementById('modeLbl').textContent='Mode: '+d.mode;
    document.getElementById('pumpLbl').textContent='Pump: '+(d.pump?'RUNNING':'OFF');
    const pc=document.getElementById('pClaim');pc.textContent=d.claimed?'Cloud Synced':'Unclaimed (Local)';pc.className='pill '+(d.claimed?'ok':'');
    const ps=document.getElementById('pSensor');ps.textContent='Sensor: '+d.sensor;ps.className='pill '+(d.sensor==='Online'?'ok':'err');
    document.getElementById('pDr').textContent='Dry-Run: '+d.dryRunState;
    document.getElementById('dId').textContent=d.deviceId;
    document.getElementById('dFw').textContent=d.fw+' / '+d.hw;
    document.getElementById('dStats').textContent=d.starts+' runs / '+Math.round(d.runSec/60)+' min';
    document.getElementById('dFb').textContent=d.fbErr?d.fbErr:(d.claimed?'Connected':'Waiting for Claim');
    document.getElementById('dHeap').textContent=d.heap+' B';
    const fb=document.getElementById('faultBox');
    if(d.fault||d.dryRunState==='COOLDOWN'){
      fb.style.display='block';
      document.getElementById('faultText').textContent=d.fault?('FAULT: '+d.faultReason):('Dry-Run Cooldown: auto-retry in '+d.cooldown+'s');
    }else{fb.style.display='none';}
  }catch(e){}
}
async function scanWifi(){
  const sel=document.getElementById('wList');sel.innerHTML='<option>Scanning...</option>';
  const nets=await(await fetch('/api/scan')).json();
  sel.innerHTML='<option value="">-- Select Wi-Fi --</option>'+nets.map(s=>'<option value="'+s+'">'+s+'</option>').join('');
}
async function saveWifi(){
  const s=document.getElementById('wSsid').value.trim(),p=document.getElementById('wPass').value;
  if(!s){alert('Enter SSID');return;}
  alert(await(await fetch('/api/wifi?ssid='+encodeURIComponent(s)+'&pass='+encodeURIComponent(p),{method:'POST'})).text());
}
async function clearWifi(){if(confirm('Forget saved Home Wi-Fi?')){await post('/api/wifi?clear=1');alert('Wi-Fi cleared.');}}
async function saveCfg(){
  const q=new URLSearchParams({
    pin:document.getElementById('pin').value,sb:document.getElementById('sBot').value,
    uh:document.getElementById('uHgt').value,cap:document.getElementById('tCap').value,
    on:document.getElementById('pOn').value,off:document.getElementById('pOff').value,
    dre:document.getElementById('drEn').checked?'1':'0',drt:document.getElementById('drSec').value,
    drr:document.getElementById('drRise').value,drc:document.getElementById('drCool').value
  });
  alert(await(await fetch('/api/config?'+q.toString(),{method:'POST'})).text());loadCfg();
}
async function rebootHub(){
  const pin=document.getElementById('pin').value||prompt('Enter 6-digit Device PIN:');
  if(!pin)return;
  alert(await(await fetch('/api/reboot?pin='+encodeURIComponent(pin),{method:'POST'})).text());
}
loadCfg();refresh();setInterval(refresh,1500);
</script></body></html>
)rawliteral";

void setupWebServer() {
  if (!serverPtr) serverPtr = new ESP8266WebServer(80);
  if (!serverPtr) return;
  server.on("/", HTTP_GET, []() { server.send_P(200, "text/html", LOCAL_HTML); });

  server.on("/api/status", HTTP_GET, []() {
    String sStatus = (faultActive && faultReason == "SENSOR") ? "Fault" : (sensorInitialized ? "Online" : "Offline");
    String ipStr = (WiFi.status() == WL_CONNECTED) ? WiFi.localIP().toString() : WiFi.softAPIP().toString();
    String json = "{\"serial\":\"" + escapeJsonString(String(deviceData.factory.serialNumber)) +
      "\",\"deviceId\":\"" + escapeJsonString(String(deviceData.factory.deviceId)) +
      "\",\"hw\":\"" + escapeJsonString(String(deviceData.factory.hardwareRevision)) +
      "\",\"fw\":\"" + escapeJsonString(String(FIRMWARE_VERSION)) +
      "\",\"wifi\":\"" + escapeJsonString(WiFi.status() == WL_CONNECTED ? WiFi.SSID() : String("Offline AP")) +
      "\",\"savedSsid\":\"" + escapeJsonString(String(deviceData.wifi.staSsid)) +
      "\",\"savedPass\":\"" + escapeJsonString(String(deviceData.wifi.staPassword)) +
      "\",\"ip\":\"" + ipStr +
      "\",\"level\":" + String(waterLevelPercent, 1) +
      ",\"dist\":" + String(filteredDistance, 1) +
      ",\"cap\":" + String(deviceData.user.tankCapacityLiters) +
      ",\"mode\":\"" + String(currentMode == MODE_AUTO ? "AUTO" : "MANUAL") +
      "\",\"motorType\":\"" + String(getMotorTypeString()) +
      "\",\"pump\":" + String(pumpRunning ? "true" : "false") +
      ",\"sensor\":\"" + sStatus +
      "\",\"fault\":" + String(faultActive ? "true" : "false") +
      ",\"faultReason\":\"" + faultReason +
      "\",\"dryRunState\":\"" + getDryRunStateString() +
      "\",\"cooldown\":" + String(dryRunCooldownRemainingSec) +
      ",\"claimed\":" + String(deviceClaimed ? "true" : "false") +
      ",\"starts\":" + String(deviceData.runtime.totalPumpStarts) +
      ",\"runSec\":" + String(deviceData.runtime.totalPumpRuntimeSeconds) +
      ",\"fbErr\":\"" + escapeJsonString(lastFirebaseError) +
      "\",\"heap\":" + String(ESP.getFreeHeap()) + "}";
    server.send(200, "application/json", json);
  });

  server.on("/api/config", HTTP_GET, []() {
    String json = "{\"sb\":" + String(deviceData.user.sensorToBottom, 1) +
      ",\"uh\":" + String(deviceData.user.usableHeight, 1) +
      ",\"cap\":" + String(deviceData.user.tankCapacityLiters) +
      ",\"on\":" + String(deviceData.user.pumpOnLevel, 0) +
      ",\"off\":" + String(deviceData.user.pumpOffLevel, 0) +
      ",\"dre\":" + String(deviceData.user.dryRunEnabled ? "true" : "false") +
      ",\"drt\":" + String(deviceData.user.dryRunTimeoutSec) +
      ",\"drr\":" + String(deviceData.user.dryRunMinRisePct) +
      ",\"drc\":" + String(deviceData.user.dryRunRetryCooldownSec) +
      ",\"mt\":\"" + String(getMotorTypeString()) + "\"}";
    server.send(200, "application/json", json);
  });

  server.on("/api/scan", HTTP_GET, []() {
    if (staScanInProgress) {
      WiFi.scanDelete();
      staScanInProgress = false;
    }
    WiFi.scanDelete();
    int res = WiFi.scanNetworks(true, false); // Async scan while keeping relays, button & LED alive
    unsigned long scanStart = millis();
    while (res == WIFI_SCAN_RUNNING && (millis() - scanStart) < 5000UL) {
      updateRelayPulses();
      updateButton();
      updateStatusLED();
      yield();
      res = WiFi.scanComplete();
    }
    int n = (res > 0) ? min(res, 15) : 0;
    bool details = (server.arg("details") == "1");
    String arr = "[";
    bool first = true;
    for (int i = 0; i < n; i++) {
      String ssid = WiFi.SSID(i);
      if (ssid.length() == 0) continue;
      if (!first) arr += ",";
      first = false;
      if (details) {
        bool isOpen = (WiFi.encryptionType(i) == ENC_TYPE_NONE);
        arr += "{\"ssid\":\"" + escapeJsonString(ssid) +
               "\",\"rssi\":" + String(WiFi.RSSI(i)) +
               ",\"open\":" + String(isOpen ? "true" : "false") + "}";
      } else {
        arr += "\"" + escapeJsonString(ssid) + "\"";
      }
    }
    arr += "]";
    WiFi.scanDelete();
    server.send(200, "application/json", arr);
  });

  server.on("/api/start", HTTP_POST, []() {
    if (!faultActive) startPump("Local Web UI");
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/stop", HTTP_POST, []() {
    stopPump("Local Web UI");
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/mode", HTTP_POST, []() {
    if (server.arg("set") == "auto") setSystemMode(MODE_AUTO, "Local Web UI");
    else if (server.arg("set") == "manual") setSystemMode(MODE_MANUAL, "Local Web UI");
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/clearfault", HTTP_POST, []() {
    clearSystemFault("Local Web UI");
    server.send(200, "text/plain", "Cleared");
  });

  server.on("/api/wifi", HTTP_POST, []() {
    if (server.arg("clear") == "1") {
      deviceData.wifi.staSsid[0] = '\0';
      deviceData.wifi.staPassword[0] = '\0';
      saveEEPROM();
      pendingWifiConnect = false;
      WiFi.disconnect();
      enterFallbackAP();
      server.send(200, "text/plain", "Wi-Fi cleared");
      return;
    }
    String ssid = server.arg("ssid"), pass = server.arg("pass");
    if (ssid.length() == 0) { server.send(400, "text/plain", "SSID required"); return; }
    ssid.toCharArray(deviceData.wifi.staSsid, sizeof(deviceData.wifi.staSsid));
    pass.toCharArray(deviceData.wifi.staPassword, sizeof(deviceData.wifi.staPassword));
    deviceData.wifi.magic = FLOSYNC_MAGIC;
    deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
    saveEEPROM();
    server.send(200, "text/plain", "Wi-Fi saved! Hub is connecting...");
    // Non-blocking deferred STA join so HTTP 200 flushes cleanly before SoftAP drops
    pendingWifiConnect = true;
    pendingWifiConnectAtMs = millis() + 350;
  });

  server.on("/api/config", HTTP_POST, []() {
    if (server.arg("pin") != String(deviceData.factory.devicePin)) {
      server.send(403, "text/plain", "Invalid Device PIN");
      return;
    }
    if (server.hasArg("sb") && server.arg("sb").toFloat() >= 20.0f) deviceData.user.sensorToBottom = server.arg("sb").toFloat();
    if (server.hasArg("uh") && server.arg("uh").toFloat() >= 10.0f && server.arg("uh").toFloat() < deviceData.user.sensorToBottom)
      deviceData.user.usableHeight = server.arg("uh").toFloat();
    if (server.hasArg("cap") && server.arg("cap").toInt() >= 50) deviceData.user.tankCapacityLiters = (uint16_t)server.arg("cap").toInt();
    if (server.hasArg("on")) deviceData.user.pumpOnLevel = constrain(server.arg("on").toFloat(), 0.0f, 95.0f);
    if (server.hasArg("off")) deviceData.user.pumpOffLevel = constrain(server.arg("off").toFloat(), 5.0f, 100.0f);
    if (deviceData.user.pumpOnLevel >= deviceData.user.pumpOffLevel) {
      deviceData.user.pumpOnLevel = DEFAULT_PUMP_ON_LEVEL;
      deviceData.user.pumpOffLevel = DEFAULT_PUMP_OFF_LEVEL;
    }
    if (server.hasArg("dre")) deviceData.user.dryRunEnabled = (server.arg("dre") == "1");
    if (server.hasArg("drt") && server.arg("drt").toInt() >= 15) deviceData.user.dryRunTimeoutSec = (uint16_t)server.arg("drt").toInt();
    if (server.hasArg("drr") && server.arg("drr").toInt() >= 1) deviceData.user.dryRunMinRisePct = (uint8_t)server.arg("drr").toInt();
    if (server.hasArg("drc") && server.arg("drc").toInt() >= 30) deviceData.user.dryRunRetryCooldownSec = (uint16_t)server.arg("drc").toInt();

    saveEEPROM();
    if (deviceClaimed) localConfigDirty = true;
    else unclaimedRegistered = false;
    server.send(200, "text/plain", "Configuration Saved!");
  });

  server.on("/api/reboot", HTTP_POST, []() {
    if (server.arg("pin") != String(deviceData.factory.devicePin)) {
      server.send(403, "text/plain", "Invalid Device PIN");
      return;
    }
    server.send(200, "text/plain", "Rebooting Hub...");
    saveEEPROM();
    pendingReboot = true;
    pendingRebootAtMs = millis() + 300;
  });

  server.begin();
  Serial.println("[HTTP] Local Web Server active on port 80.");
}

// ==========================================================
// SETUP & LOOP
// ==========================================================

void setup() {
  Serial.begin(115200);
  delay(200);
  Serial.println("\n=== FloSync Hub " FIRMWARE_VERSION " ===");
  Serial.println("[CFG] Relay Logic   : " + String(RELAY_ACTIVE_LOW ? "ACTIVE-LOW (Idle=HIGH, Active=LOW)" : "ACTIVE-HIGH (Idle=LOW, Active=HIGH)"));

  // Pre-load relay outputs to OFF BEFORE pinMode(..., OUTPUT) to prevent Active-LOW boot chatter
  digitalWrite(PIN_START_RELAY, RELAY_OFF);
  digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
  pinMode(PIN_START_RELAY, OUTPUT);
  pinMode(PIN_STOP_RELAY, OUTPUT);
  digitalWrite(PIN_START_RELAY, RELAY_OFF);
  digitalWrite(PIN_STOP_RELAY, RELAY_OFF);

  pinMode(PIN_TRIG, OUTPUT);
  pinMode(PIN_ECHO, INPUT);
  pinMode(PIN_BUTTON, INPUT_PULLUP);
  pinMode(PIN_LED_RED, OUTPUT);
  pinMode(PIN_LED_GREEN, OUTPUT);
  pinMode(PIN_LED_BLUE, OUTPUT);

  setLED(true, true, true); // Brief White boot indicator

  loadEEPROM();
  Serial.println("[CFG] Motor Unit    : " + String(isSubmersibleMotor() ? "SUBMERSIBLE (Dual-Relay Pulse)" : "NORMAL MOTOR (IN1 Direct Latch)"));

  if (deviceData.runtime.lastPumpRunning) {
    if (isSubmersibleMotor()) {
      Serial.println("[SAFETY] Power restored after active run -> safe STOP pulse.");
      digitalWrite(PIN_STOP_RELAY, RELAY_ON);
      delay(RELAY_PULSE_MS);
      digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
    } else {
      Serial.println("[SAFETY] Power restored after active run -> keeping IN1 relay OFF.");
      digitalWrite(PIN_START_RELAY, RELAY_OFF);
      digitalWrite(PIN_STOP_RELAY, RELAY_OFF);
    }
    deviceData.runtime.lastPumpRunning = false;
    saveEEPROM();
  }

  // Execute pending HTTPS OTA BEFORE initializing WebServer, ArduinoOTA, interrupts, or Firebase (~45KB clean heap!)
  runPendingCleanBootOta();

  // Attach hardware GPIO interrupt on D7 so button presses are captured in microseconds even mid-HTTPS!
  isrButtonPressed = (digitalRead(PIN_BUTTON) == LOW);
  isrButtonDownMs = millis();
  isrLastEdgeMs = millis();
  attachInterrupt(digitalPinToInterrupt(PIN_BUTTON), onButtonEdgeISR, CHANGE);

  // Start 20ms cooperative Ticker so relays & LEDs stay buttery smooth concurrently with Wi-Fi/Firebase
  realtimeTicker.attach_ms(20, onRealtimeTicker);

  // Non-blocking Wi-Fi join so push button, sensor, relays, LEDs & Web UI work immediately at boot!
  connectHomeWiFi(false);
  setupWebServer();
}

void loop() {
  if (pendingReboot && (long)(millis() - pendingRebootAtMs) >= 0) {
    pendingReboot = false;
    ESP.restart();
  }
  updateRelayPulses();
  updateButton();
  updateStatusLED();
  if (serverPtr) server.handleClient();
  updateSmartConfig();
  updateSensor();
  updateDryRunProtection();
  updateAutomation();
  updateWiFiConnectivity();
  updateFirebase();
  updateRelayPulses();

  if (otaEnabled && WiFi.status() == WL_CONNECTED) ArduinoOTA.handle();

  if (millis() - lastRuntimeSave >= RUNTIME_SAVE_INTERVAL_MS) {
    lastRuntimeSave = millis();
    if (pumpRunning) {
      deviceData.runtime.totalPumpRuntimeSeconds += 60;
      saveEEPROM();
    }
  }

  updateStatusLED();
  yield();
}
