/*
   ==========================================================================
             FloSync Hub — Unified Firebase + Offline AP Firmware
   ==========================================================================

   Board:
     LOLIN(WEMOS) D1 mini / ESP8266 (Single-Hub Wired HC-SR04 Architecture)

   Features:
     1. Factory EEPROM identity & calibration via FloSyncConfig.h (v2)
        (auto-migrates v1 provisioned units without losing Device ID / Serial)
     2. STA-First Wi-Fi with Automatic Offline AP Fallback:
        - Connects to saved Home Wi-Fi first for Firebase Realtime Database,
          NTP timestamps, and optional ArduinoOTA.
        - If Home Wi-Fi is unset or drops offline (>30s), starts the factory
          Local AP (FloSync-XXXXXX at 192.168.4.1) serving the full offline
          web dashboard + Wi-Fi setup page, while periodically retrying STA.
        - Supports ESP SmartConfig (hold physical button 5 seconds) to pair
          from the FloSync Android app's SmartConfig screen.
     3. Wired HC-SR04 Ultrasonic Sensor Engine (D5/D6):
        - Median-of-5 + adaptive smoothing + consecutive fault detection.
        - Standardized Sensor-to-Bottom & Usable Height (cm) calibration.
     4. Non-Blocking Dual-Relay Motor Control (D1 START / D2 STOP 500ms pulse)
        - Power-restore safety check, physical button override (D7), RGB LED.
     5. Configurable Dry Run Protection:
        - Monitors water level gain over `dryRunTimeoutSec` against `dryRunMinRisePct`.
        - On first dry-run trigger: stops pump, logs event, enters COOLDOWN for
          `dryRunRetryCooldownSec`, then automatically retries ONCE.
        - If retry also fails: stops pump and locks in DRY_RUN FAULT until
          cleared via Android App, Local Web UI, or hardware button.
     6. Full 1:1 Firebase RTDB Sync under /devices/<serialNumber>/ matching
        the FloSync Android App (Dashboard, Calibration, Hub Diagnostics, Logs,
        Wi-Fi Sheet, OTA toggle, Remote Reset).

   Required Arduino Libraries:
     - Firebase ESP8266 Client by Mobizt (FirebaseESP8266.h)
     - ESP8266WiFi, ESP8266WebServer, ArduinoOTA, EEPROM (built into ESP8266 core)
*/

#include <Arduino.h>
#include <ESP8266WiFi.h>
#include <ESP8266WebServer.h>
#include <ArduinoOTA.h>
#include <EEPROM.h>
#include <FirebaseESP8266.h>
#include <time.h>
#include "FloSyncConfig.h"

// ==========================================================
// FIREBASE & TIME CONFIGURATION
// Replace FIREBASE_AUTH with your RTDB secret or auth token
// ==========================================================

#define FIREBASE_HOST "flosync0-default-rtdb.asia-southeast1.firebasedatabase.app"
#define FIREBASE_AUTH "YOUR_FIREBASE_DATABASE_SECRET"

#define FIRMWARE_VERSION "2.1.0-wired-fb"

// Default timezone offset in seconds (19800 = UTC+5:30 IST; adjust as needed)
#define NTP_GMT_OFFSET_SEC 19800
#define NTP_DST_OFFSET_SEC 0

// ==========================================================
// HARDWARE PINOUT (LOLIN WEMOS D1 MINI)
// ==========================================================

#define PIN_TRIG        D5
#define PIN_ECHO        D6
#define PIN_START_RELAY D1
#define PIN_STOP_RELAY  D2
#define PIN_BUTTON      D7
#define PIN_LED_RED     D0
#define PIN_LED_GREEN   D3
#define PIN_LED_BLUE    D8

// ==========================================================
// SYSTEM CONSTANTS & TIMING
// ==========================================================

const unsigned long RELAY_PULSE_MS            = 500;
const unsigned long SENSOR_INTERVAL_MS        = 1000;
const unsigned long BUTTON_DEBOUNCE_MS        = 40;
const unsigned long BUTTON_SMARTCONFIG_MS     = 5000;
const unsigned long STA_BOOT_TIMEOUT_MS       = 15000;
const unsigned long STA_OFFLINE_AP_DELAY_MS   = 30000;
const unsigned long STA_RETRY_INTERVAL_MS     = 60000;
const unsigned long FB_TELEMETRY_CHECK_MS     = 1000;
const unsigned long FB_COMMAND_INTERVAL_MS    = 1500;
const unsigned long FB_CLAIM_CHECK_INTERVAL_MS = 15000;
const unsigned long RUNTIME_SAVE_INTERVAL_MS  = 60000;
const float WATER_LEVEL_HYSTERESIS_PCT        = 0.7f;

const float MAX_VALID_DISTANCE_CM = 400.0f;
const float MIN_VALID_DISTANCE_CM = 2.0f;
const uint8_t SENSOR_FAULT_LIMIT  = 5;

const IPAddress AP_LOCAL_IP(192, 168, 4, 1);
const IPAddress AP_GATEWAY(192, 168, 4, 1);
const IPAddress AP_SUBNET(255, 255, 255, 0);

// ==========================================================
// STATE ENUMS & GLOBALS
// ==========================================================

enum SystemMode : uint8_t {
  MODE_AUTO   = 0,
  MODE_MANUAL = 1
};

enum DryRunState : uint8_t {
  DR_IDLE       = 0,
  DR_MONITORING = 1,
  DR_COOLDOWN   = 2,
  DR_FAULT      = 3
};

FloSyncEEPROM deviceData;
ESP8266WebServer server(80);
FirebaseData fbData;
FirebaseConfig fbConfig;
FirebaseAuth fbAuth;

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

// Connectivity & cloud-sync timers
unsigned long staDisconnectedSince = 0;
unsigned long lastStaRetryTime = 0;
unsigned long lastTelemetryCheckTime = 0;
unsigned long lastCommandPollTime = 0;
unsigned long lastClaimCheckTime = 0;
bool telemetryDirty = true;

// Change-driven delta telemetry tracking (prevents idle Firebase writes)
bool hasPushedInitialTelemetry = false;
int lastPushedWaterLevel = -1;
bool lastPushedPumpRunning = false;
uint8_t lastPushedMode = 255;
String lastPushedSensorStatus = "";
bool lastPushedFault = false;
String lastPushedFaultReason = "";
String lastPushedDryRunState = "";
int lastPushedCooldownRemaining = -1;
unsigned long lastPushedLastRunDuration = 0;

// Sensor state
float rawDistance = 0.0f;
float filteredDistance = 0.0f;
float waterLevelPercent = 0.0f;
bool sensorInitialized = false;
uint8_t consecutiveSensorErrors = 0;
unsigned long lastSensorRead = 0;

// Pump & Fault state
SystemMode currentMode = MODE_AUTO;
bool pumpRunning = false;
bool faultActive = false;
String faultReason = "NONE"; // "NONE", "SENSOR", "DRY_RUN"
bool manualOverride = false;
bool overrideActive = false;
unsigned long pumpStartEpochMs = 0;
unsigned long lastRunDurationSec = 0;

// Dry Run Protection state
DryRunState dryRunState = DR_IDLE;
uint8_t dryRunRetryCount = 0;
float dryRunBaselineLevel = 0.0f;
unsigned long dryRunWindowStartMs = 0;
unsigned long dryRunCooldownStartMs = 0;
int dryRunCooldownRemainingSec = 0;

// Non-blocking relay pulse state
bool startPulseActive = false;
bool stopPulseActive = false;
unsigned long pulseStartTime = 0;

// Button debounce & long-press
bool lastButtonReading = HIGH;
bool stableButtonState = HIGH;
unsigned long lastButtonChange = 0;
unsigned long buttonPressedAt = 0;
bool longPressHandled = false;

// Runtime tracking
unsigned long lastRuntimeSave = 0;

// Forward declarations
void startPump(const char* sourceLog);
void stopPump(const char* sourceLog);
void logEventToFirebase(const String& message);
void saveEEPROM();
void enterFallbackAP();
void stopFallbackAP();
void connectHomeWiFi(bool blockingBoot);
void setupWebServer();

// ==========================================================
// HELPERS
// ==========================================================

String getDryRunStateString()
{
  switch (dryRunState)
  {
    case DR_MONITORING: return "MONITORING";
    case DR_COOLDOWN:   return "COOLDOWN";
    case DR_FAULT:      return "FAULT";
    default:            return "IDLE";
  }
}

String getFormattedTimestamp()
{
  time_t now = time(nullptr);
  if (now > 1600000000)
  {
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

// ==========================================================
// EEPROM LOAD / MIGRATION / SAVE
// ==========================================================

void applyDefaultUserConfig()
{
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
}

void loadEEPROM()
{
  EEPROM.begin(FLOSYNC_EEPROM_SIZE);
  EEPROM.get(0, deviceData);

  if (deviceData.factory.magic != FLOSYNC_MAGIC)
  {
    Serial.println("[EEPROM] Unprovisioned device! Initializing fallback factory identity.");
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
  }
  else if (deviceData.factory.version < FLOSYNC_CONFIG_VERSION || deviceData.user.version < FLOSYNC_CONFIG_VERSION)
  {
    Serial.println("[EEPROM] Migrating v1 provisioned unit to v2 while preserving factory identity...");
    FactoryData preservedFactory = deviceData.factory;
    preservedFactory.version = FLOSYNC_CONFIG_VERSION;
    memset(&deviceData, 0, sizeof(deviceData));
    deviceData.factory = preservedFactory;
    applyDefaultUserConfig();
    deviceData.wifi.magic = FLOSYNC_MAGIC;
    deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
    deviceData.runtime.magic = FLOSYNC_MAGIC;
    deviceData.runtime.version = FLOSYNC_CONFIG_VERSION;
    saveEEPROM();
  }

  // Clamp/sanitize loaded config
  if (deviceData.user.sensorToBottom < 20.0f || deviceData.user.sensorToBottom > 400.0f)
    deviceData.user.sensorToBottom = DEFAULT_SENSOR_TO_BOTTOM_CM;
  if (deviceData.user.usableHeight < 10.0f || deviceData.user.usableHeight >= deviceData.user.sensorToBottom)
    deviceData.user.usableHeight = deviceData.user.sensorToBottom - 10.0f;
  if (deviceData.user.tankCapacityLiters < 50)
    deviceData.user.tankCapacityLiters = DEFAULT_TANK_CAPACITY_LITERS;
  if (deviceData.user.dryRunTimeoutSec < 15)
    deviceData.user.dryRunTimeoutSec = DEFAULT_DRY_RUN_TIMEOUT_SEC;
  if (deviceData.user.dryRunMinRisePct < 1)
    deviceData.user.dryRunMinRisePct = DEFAULT_DRY_RUN_MIN_RISE_PCT;
  if (deviceData.user.dryRunRetryCooldownSec < 30)
    deviceData.user.dryRunRetryCooldownSec = DEFAULT_DRY_RUN_COOLDOWN_SEC;

  currentMode = (deviceData.runtime.lastMode == MODE_MANUAL) ? MODE_MANUAL : MODE_AUTO;
  lastRunDurationSec = deviceData.runtime.lastRunDurationSec;
  deviceBasePath = "/devices/" + String(deviceData.factory.serialNumber);
  unclaimedPath = "/unclaimed_devices/" + String(deviceData.factory.serialNumber);

  Serial.print("[ID] Serial: ");
  Serial.println(deviceData.factory.serialNumber);
  Serial.print("[FB] Claimed Path  : ");
  Serial.println(deviceBasePath);
  Serial.print("[FB] Unclaimed Path: ");
  Serial.println(unclaimedPath);
}

void saveEEPROM()
{
  deviceData.runtime.lastMode = (uint8_t)currentMode;
  deviceData.runtime.lastPumpRunning = pumpRunning;
  deviceData.runtime.lastRunDurationSec = lastRunDurationSec;
  EEPROM.put(0, deviceData);
  EEPROM.commit();
}

// ==========================================================
// RGB STATUS LED
// ==========================================================

void setLED(bool r, bool g, bool b)
{
  digitalWrite(PIN_LED_RED,   r ? HIGH : LOW);
  digitalWrite(PIN_LED_GREEN, g ? HIGH : LOW);
  digitalWrite(PIN_LED_BLUE,  b ? HIGH : LOW);
}

void updateStatusLED()
{
  bool blinkFast = ((millis() / 300) % 2) == 0;
  bool blinkSlow = ((millis() / 800) % 2) == 0;

  if (smartConfigActive)
  {
    // Purple fast blink = SmartConfig listening
    setLED(blinkFast, false, blinkFast);
  }
  else if (faultActive)
  {
    // Red solid = Fault locked (Sensor or Dry Run)
    setLED(true, false, false);
  }
  else if (dryRunState == DR_COOLDOWN)
  {
    // Amber/Yellow slow blink = Dry Run cooldown before auto-retry
    setLED(blinkSlow, blinkSlow, false);
  }
  else if (pumpRunning)
  {
    // Blue solid = Pump running
    setLED(false, false, true);
  }
  else if (apFallbackActive)
  {
    // Purple slow pulse = Offline AP fallback active
    setLED(blinkSlow, false, blinkSlow);
  }
  else if (currentMode == MODE_MANUAL)
  {
    // Cyan = Manual standby
    setLED(false, true, true);
  }
  else
  {
    // Green = Auto standby & healthy
    setLED(false, true, false);
  }
}

// ==========================================================
// RELAY CONTROL (NON-BLOCKING 500ms PULSES)
// ==========================================================

void startPump(const char* sourceLog)
{
  if (faultActive || pumpRunning)
    return;

  digitalWrite(PIN_STOP_RELAY, LOW);
  digitalWrite(PIN_START_RELAY, HIGH);
  startPulseActive = true;
  stopPulseActive = false;
  pulseStartTime = millis();

  pumpRunning = true;
  pumpStartEpochMs = millis();
  deviceData.runtime.totalPumpStarts++;
  saveEEPROM();

  // Arm Dry Run monitor window
  if (deviceData.user.dryRunEnabled && sensorInitialized)
  {
    dryRunState = DR_MONITORING;
    dryRunBaselineLevel = waterLevelPercent;
    dryRunWindowStartMs = millis();
    dryRunCooldownRemainingSec = 0;
  }
  else
  {
    dryRunState = DR_IDLE;
  }

  telemetryDirty = true;
  Serial.print("[PUMP] START (");
  Serial.print(sourceLog);
  Serial.println(")");
  logEventToFirebase(String("Pump STARTED (") + sourceLog + ")");
}

void stopPump(const char* sourceLog)
{
  if (!pumpRunning && !startPulseActive)
    return;

  digitalWrite(PIN_START_RELAY, LOW);
  digitalWrite(PIN_STOP_RELAY, HIGH);
  stopPulseActive = true;
  startPulseActive = false;
  pulseStartTime = millis();

  if (pumpRunning)
  {
    unsigned long runSec = (millis() - pumpStartEpochMs) / 1000UL;
    lastRunDurationSec = runSec;
    deviceData.runtime.totalPumpRuntimeSeconds += runSec;
  }

  pumpRunning = false;
  if (dryRunState == DR_MONITORING)
  {
    dryRunState = DR_IDLE;
    dryRunRetryCount = 0;
  }

  saveEEPROM();
  telemetryDirty = true;
  Serial.print("[PUMP] STOP (");
  Serial.print(sourceLog);
  Serial.println(")");
  logEventToFirebase(String("Pump STOPPED (") + sourceLog + ")");
}

void updateRelayPulses()
{
  if (startPulseActive && (millis() - pulseStartTime >= RELAY_PULSE_MS))
  {
    digitalWrite(PIN_START_RELAY, LOW);
    startPulseActive = false;
  }
  if (stopPulseActive && (millis() - pulseStartTime >= RELAY_PULSE_MS))
  {
    digitalWrite(PIN_STOP_RELAY, LOW);
    stopPulseActive = false;
  }
}

void clearSystemFault(const char* source)
{
  faultActive = false;
  faultReason = "NONE";
  consecutiveSensorErrors = 0;
  dryRunState = DR_IDLE;
  dryRunRetryCount = 0;
  dryRunCooldownRemainingSec = 0;
  telemetryDirty = true;
  Serial.print("[FAULT] Cleared by ");
  Serial.println(source);
  logEventToFirebase(String("Fault cleared (") + source + ")");
}

// ==========================================================
// WIRED HC-SR04 ULTRASONIC SENSOR ENGINE
// ==========================================================

float measureSingleDistance()
{
  digitalWrite(PIN_TRIG, LOW);
  delayMicroseconds(2);
  digitalWrite(PIN_TRIG, HIGH);
  delayMicroseconds(10);
  digitalWrite(PIN_TRIG, LOW);

  unsigned long duration = pulseIn(PIN_ECHO, HIGH, 30000);
  if (duration == 0)
    return -1.0f;

  float dist = (duration * 0.0343f) / 2.0f;
  if (dist < MIN_VALID_DISTANCE_CM || dist > MAX_VALID_DISTANCE_CM)
    return -1.0f;

  return dist;
}

float measureMedianDistance()
{
  float samples[5];
  int validCount = 0;

  for (int i = 0; i < 5; i++)
  {
    float d = measureSingleDistance();
    if (d > 0)
      samples[validCount++] = d;
    delay(20);
    yield();
  }

  if (validCount < 3)
    return -1.0f;

  for (int i = 0; i < validCount - 1; i++)
  {
    for (int j = i + 1; j < validCount; j++)
    {
      if (samples[j] < samples[i])
      {
        float t = samples[i];
        samples[i] = samples[j];
        samples[j] = t;
      }
    }
  }
  return samples[validCount / 2];
}

void calculateWaterLevel()
{
  float waterHeight = deviceData.user.sensorToBottom - filteredDistance;
  float pct = (waterHeight / deviceData.user.usableHeight) * 100.0f;
  waterLevelPercent = constrain(pct, 0.0f, 100.0f);
}

void updateSensor()
{
  if (millis() - lastSensorRead < SENSOR_INTERVAL_MS)
    return;
  lastSensorRead = millis();

  float d = measureMedianDistance();
  if (d < 0)
  {
    consecutiveSensorErrors++;
    if (consecutiveSensorErrors >= SENSOR_FAULT_LIMIT)
    {
      if (!faultActive || faultReason != "SENSOR")
      {
        faultActive = true;
        faultReason = "SENSOR";
        stopPump("Sensor Fault");
        logEventToFirebase("Wired sonar sensor fault detected");
        telemetryDirty = true;
      }
    }
    return;
  }

  consecutiveSensorErrors = 0;
  if (faultActive && faultReason == "SENSOR")
  {
    faultActive = false;
    faultReason = "NONE";
    telemetryDirty = true;
  }

  rawDistance = d;
  if (!sensorInitialized)
  {
    filteredDistance = d;
    sensorInitialized = true;
  }
  else
  {
    float diff = fabs(d - filteredDistance);
    float alpha = (diff > 5.0f) ? 0.35f : 0.15f;
    filteredDistance = (alpha * d) + ((1.0f - alpha) * filteredDistance);
  }

  calculateWaterLevel();
}

// ==========================================================
// DRY RUN PROTECTION STATE MACHINE
// (Stop -> Cooldown -> 1x Auto-Retry -> Fault Lock)
// ==========================================================

void updateDryRunProtection()
{
  if (!deviceData.user.dryRunEnabled || !sensorInitialized)
    return;

  if (faultActive)
    return;

  // Case 1: Active pumping — verify water level rises within configured window
  if (pumpRunning)
  {
    if (dryRunState != DR_MONITORING)
    {
      dryRunState = DR_MONITORING;
      dryRunBaselineLevel = waterLevelPercent;
      dryRunWindowStartMs = millis();
      telemetryDirty = true;
    }

    // Water rose by at least minRisePct -> reset window & retry counter!
    if (waterLevelPercent >= (dryRunBaselineLevel + (float)deviceData.user.dryRunMinRisePct))
    {
      dryRunBaselineLevel = waterLevelPercent;
      dryRunWindowStartMs = millis();
      dryRunRetryCount = 0;
      return;
    }

    // Already full -> do not false-trip dry run near top of tank
    if (waterLevelPercent >= deviceData.user.pumpOffLevel)
      return;

    unsigned long elapsedSec = (millis() - dryRunWindowStartMs) / 1000UL;
    if (elapsedSec >= deviceData.user.dryRunTimeoutSec)
    {
      if (dryRunRetryCount == 0)
      {
        // First dry-run detection: Stop pump, enter cooldown, auto-retry once
        dryRunRetryCount = 1;
        stopPump("Dry Run — Cooldown");
        dryRunState = DR_COOLDOWN;
        dryRunCooldownStartMs = millis();
        dryRunCooldownRemainingSec = deviceData.user.dryRunRetryCooldownSec;
        telemetryDirty = true;
        Serial.println("[DRY RUN] Low rise detected -> pausing for cooldown before 1x retry.");
        logEventToFirebase("Dry run detected: stopping pump, auto-retry scheduled after cooldown");
      }
      else
      {
        // Retry also failed: Lock in DRY_RUN fault until user clears
        stopPump("Dry Run Fault");
        dryRunState = DR_FAULT;
        dryRunCooldownRemainingSec = 0;
        faultActive = true;
        faultReason = "DRY_RUN";
        telemetryDirty = true;
        Serial.println("[DRY RUN] Retry failed -> FAULT LOCKED.");
        logEventToFirebase("Dry run fault locked after failed retry — clear fault to resume");
      }
    }
    return;
  }

  // Case 2: Cooldown countdown before single automatic retry
  if (dryRunState == DR_COOLDOWN)
  {
    unsigned long elapsedCooldown = (millis() - dryRunCooldownStartMs) / 1000UL;
    if (elapsedCooldown >= deviceData.user.dryRunRetryCooldownSec)
    {
      dryRunCooldownRemainingSec = 0;
      if (waterLevelPercent < deviceData.user.pumpOffLevel)
      {
        Serial.println("[DRY RUN] Cooldown elapsed -> executing single auto-retry.");
        logEventToFirebase("Dry run cooldown complete — starting automatic retry");
        startPump("Dry Run Auto-Retry");
      }
      else
      {
        dryRunState = DR_IDLE;
        dryRunRetryCount = 0;
        telemetryDirty = true;
      }
    }
    else
    {
      int remaining = (int)(deviceData.user.dryRunRetryCooldownSec - elapsedCooldown);
      if (remaining != dryRunCooldownRemainingSec)
      {
        dryRunCooldownRemainingSec = remaining;
      }
    }
  }
}

// ==========================================================
// AUTOMATION & PHYSICAL BUTTON
// ==========================================================

void updateAutomation()
{
  if (faultActive || !sensorInitialized || dryRunState == DR_COOLDOWN)
    return;

  if (currentMode != MODE_AUTO)
    return;

  if (overrideActive)
  {
    if (manualOverride && waterLevelPercent >= deviceData.user.pumpOffLevel)
    {
      stopPump("Tank Full");
      overrideActive = false;
    }
    else if (!manualOverride && waterLevelPercent <= deviceData.user.pumpOnLevel)
    {
      overrideActive = false;
    }
    return;
  }

  if (!pumpRunning && waterLevelPercent <= deviceData.user.pumpOnLevel)
  {
    startPump("Auto Low Level");
  }
  else if (pumpRunning && waterLevelPercent >= deviceData.user.pumpOffLevel)
  {
    stopPump("Auto Tank Full");
  }
}

void startSmartConfigMode()
{
  if (smartConfigActive)
    return;
  Serial.println("[SMARTCONFIG] Starting ESP-Touch SmartConfig listener...");
  stopFallbackAP();
  WiFi.mode(WIFI_STA);
  WiFi.beginSmartConfig();
  smartConfigActive = true;
}

void updateSmartConfig()
{
  if (!smartConfigActive)
    return;

  if (WiFi.smartConfigDone())
  {
    Serial.println("[SMARTCONFIG] Credentials received!");
    String newSsid = WiFi.SSID();
    String newPass = WiFi.psk();
    newSsid.toCharArray(deviceData.wifi.staSsid, sizeof(deviceData.wifi.staSsid));
    newPass.toCharArray(deviceData.wifi.staPassword, sizeof(deviceData.wifi.staPassword));
    deviceData.wifi.magic = FLOSYNC_MAGIC;
    deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
    saveEEPROM();
    smartConfigActive = false;
    connectHomeWiFi(false);
  }
}

void updateButton()
{
  bool reading = digitalRead(PIN_BUTTON);

  if (reading != lastButtonReading)
  {
    lastButtonChange = millis();
    lastButtonReading = reading;
  }

  if ((millis() - lastButtonChange) > BUTTON_DEBOUNCE_MS)
  {
    if (reading != stableButtonState)
    {
      stableButtonState = reading;
      if (stableButtonState == LOW)
      {
        buttonPressedAt = millis();
        longPressHandled = false;
      }
      else
      {
        // Released before long-press threshold -> short press action
        if (!longPressHandled)
        {
          if (faultActive || dryRunState == DR_COOLDOWN)
          {
            clearSystemFault("Hardware Button");
          }
          else if (pumpRunning)
          {
            stopPump("Hardware Button");
            if (currentMode == MODE_AUTO)
            {
              manualOverride = false;
              overrideActive = true;
            }
          }
          else
          {
            startPump("Hardware Button");
            if (currentMode == MODE_AUTO)
            {
              manualOverride = true;
              overrideActive = true;
            }
          }
        }
      }
    }
    else if (stableButtonState == LOW && !longPressHandled &&
             (millis() - buttonPressedAt >= BUTTON_SMARTCONFIG_MS))
    {
      longPressHandled = true;
      startSmartConfigMode();
    }
  }
}

// ==========================================================
// STA-FIRST WI-FI + AUTOMATIC OFFLINE AP FALLBACK
// ==========================================================

void enterFallbackAP()
{
  if (apFallbackActive)
    return;
  Serial.print("[AP] Starting offline fallback AP: ");
  Serial.println(deviceData.factory.apSsid);

  WiFi.mode(WIFI_AP_STA);
  WiFi.softAPConfig(AP_LOCAL_IP, AP_GATEWAY, AP_SUBNET);
  WiFi.softAP(deviceData.factory.apSsid, deviceData.factory.apPassword);
  apFallbackActive = true;
}

void stopFallbackAP()
{
  if (!apFallbackActive)
    return;
  Serial.println("[AP] Home Wi-Fi restored -> stopping offline fallback AP.");
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  apFallbackActive = false;
}

void initFirebaseIfNeeded()
{
  if (firebaseInitialized || WiFi.status() != WL_CONNECTED)
    return;

  configTime(NTP_GMT_OFFSET_SEC, NTP_DST_OFFSET_SEC, "pool.ntp.org", "time.nist.gov");

  fbConfig.database_url = FIREBASE_HOST;
  fbConfig.signer.tokens.legacy_token = FIREBASE_AUTH;
  Firebase.begin(&fbConfig, &fbAuth);
  Firebase.reconnectWiFi(true);
  fbData.setBSSLBufferSize(1024, 1024);

  firebaseInitialized = true;
  firebaseBootSynced = false;
  deviceClaimed = false;
  claimStatusChecked = false;
  unclaimedRegistered = false;
  hasPushedInitialTelemetry = false;
  lastClaimCheckTime = 0;
  Serial.println("[FB] Firebase initialized. Checking device claim status...");
}

void connectHomeWiFi(bool blockingBoot)
{
  if (strlen(deviceData.wifi.staSsid) == 0)
  {
    Serial.println("[WIFI] No saved Home Wi-Fi credentials -> launching offline AP.");
    enterFallbackAP();
    return;
  }

  Serial.print("[WIFI] Connecting to Home Wi-Fi: ");
  Serial.println(deviceData.wifi.staSsid);

  if (!apFallbackActive)
    WiFi.mode(WIFI_STA);

  WiFi.begin(deviceData.wifi.staSsid, deviceData.wifi.staPassword);

  if (blockingBoot)
  {
    unsigned long startMs = millis();
    while (WiFi.status() != WL_CONNECTED && (millis() - startMs) < STA_BOOT_TIMEOUT_MS)
    {
      delay(200);
      yield();
    }

    if (WiFi.status() == WL_CONNECTED)
    {
      Serial.print("[WIFI] Connected! IP: ");
      Serial.println(WiFi.localIP());
      staDisconnectedSince = 0;
      initFirebaseIfNeeded();
    }
    else
    {
      Serial.println("[WIFI] Boot connection timed out -> starting offline fallback AP.");
      staDisconnectedSince = millis();
      enterFallbackAP();
    }
  }
}

void updateWiFiConnectivity()
{
  if (smartConfigActive)
    return;

  if (WiFi.status() == WL_CONNECTED)
  {
    staDisconnectedSince = 0;
    if (apFallbackActive)
    {
      stopFallbackAP();
    }
    initFirebaseIfNeeded();
    return;
  }

  // Disconnected from Home Wi-Fi
  if (staDisconnectedSince == 0)
    staDisconnectedSince = millis();

  if (!apFallbackActive && (millis() - staDisconnectedSince >= STA_OFFLINE_AP_DELAY_MS))
  {
    enterFallbackAP();
  }

  // Periodically retry Home Wi-Fi in the background
  if (strlen(deviceData.wifi.staSsid) > 0 && (millis() - lastStaRetryTime >= STA_RETRY_INTERVAL_MS))
  {
    lastStaRetryTime = millis();
    Serial.println("[WIFI] Retrying Home Wi-Fi in background...");
    WiFi.begin(deviceData.wifi.staSsid, deviceData.wifi.staPassword);
  }
}

// ==========================================================
// ARDUINO OTA (CONTROLLED FROM HUB DIAGNOSTICS SCREEN)
// ==========================================================

void setOtaState(bool enable)
{
  if (enable && !otaEnabled)
  {
    ArduinoOTA.setHostname(deviceData.factory.apSsid);
    ArduinoOTA.onStart([]() { Serial.println("[OTA] Update starting..."); });
    ArduinoOTA.onEnd([]() { Serial.println("[OTA] Update complete."); });
    ArduinoOTA.onError([](ota_error_t error) { Serial.printf("[OTA] Error[%u]\n", error); });
    ArduinoOTA.begin();
    otaEnabled = true;
    Serial.println("[OTA] Enabled.");
  }
  else if (!enable && otaEnabled)
  {
    ArduinoOTA.end();
    otaEnabled = false;
    Serial.println("[OTA] Disabled.");
  }
}

// ==========================================================
// FIREBASE REALTIME DATABASE SYNC (1:1 WITH ANDROID APP)
// ==========================================================

void logEventToFirebase(const String& message)
{
  // Strictly never write logs to /devices/<serial> while device is unclaimed
  if (!deviceClaimed || !firebaseInitialized || WiFi.status() != WL_CONNECTED || !Firebase.ready())
    return;

  String logsPath = deviceBasePath + "/logs";
  int slot = 1;
  if (Firebase.getInt(fbData, logsPath + "/next_log_slot"))
  {
    slot = fbData.intData();
    if (slot < 1 || slot > 10) slot = 1;
  }

  FirebaseJson entry;
  entry.set("timestamp", getFormattedTimestamp());
  entry.set("message", message);
  Firebase.setJSON(fbData, logsPath + "/log_" + String(slot), entry);

  int nextSlot = (slot % 10) + 1;
  Firebase.setInt(fbData, logsPath + "/next_log_slot", nextSlot);
}

void registerUnclaimedDeviceOnce()
{
  if (unclaimedRegistered || deviceClaimed || !Firebase.ready())
    return;

  FirebaseJson info;
  info.set("deviceId", String(deviceData.factory.deviceId));
  info.set("serialNumber", String(deviceData.factory.serialNumber));
  info.set("hardwareRevision", String(deviceData.factory.hardwareRevision));
  info.set("firmwareVersion", String(FIRMWARE_VERSION));
  info.set("apSsid", String(deviceData.factory.apSsid));
  info.set("status", "unclaimed");
  info.set("registeredAt", getFormattedTimestamp());

  // Share provisioned local defaults so the Android app inherits them on account sign-up
  info.set("config/sensorToBottom", (int)deviceData.user.sensorToBottom);
  info.set("config/usableHeight", (int)deviceData.user.usableHeight);
  info.set("config/tankCapacity", (int)deviceData.user.tankCapacityLiters);
  info.set("config/minWaterLevel", (int)deviceData.user.pumpOnLevel);
  info.set("config/maxWaterLevel", (int)deviceData.user.pumpOffLevel);
  info.set("config/dryRunEnabled", deviceData.user.dryRunEnabled);
  info.set("config/dryRunTimeoutSec", (int)deviceData.user.dryRunTimeoutSec);
  info.set("config/dryRunMinRisePct", (int)deviceData.user.dryRunMinRisePct);
  info.set("config/dryRunRetryCooldownSec", (int)deviceData.user.dryRunRetryCooldownSec);

  if (Firebase.updateNode(fbData, unclaimedPath, info))
  {
    unclaimedRegistered = true;
    Serial.print("[CLAIM] Registered once at ");
    Serial.println(unclaimedPath);
    Serial.println("[CLAIM] Running in Local-Only mode until an account claims this serial.");
  }
}

void checkDeviceClaimStatus()
{
  if (deviceClaimed || !Firebase.ready())
    return;

  if (claimStatusChecked && (millis() - lastClaimCheckTime < FB_CLAIM_CHECK_INTERVAL_MS))
    return;
  lastClaimCheckTime = millis();

  if (Firebase.getString(fbData, deviceBasePath + "/ownerUid"))
  {
    if (fbData.dataType() == "string" && fbData.stringData().length() > 0)
    {
      deviceClaimed = true;
      claimStatusChecked = true;
      firebaseBootSynced = false;
      hasPushedInitialTelemetry = false;
      Serial.println("[CLAIM] Owner verified in /devices -> enabling full cloud sync!");
      return;
    }
  }

  // Only mark unclaimed & register when HTTP call itself reached Firebase cleanly
  if (fbData.httpCode() == FIREBASE_ERROR_HTTP_CODE_OK)
  {
    deviceClaimed = false;
    claimStatusChecked = true;
    if (!unclaimedRegistered)
    {
      registerUnclaimedDeviceOnce();
    }
  }
}

void pullInitialConfigFromFirebase()
{
  String cfgPath = deviceBasePath + "/config";
  bool changed = false;

  if (Firebase.getFloat(fbData, cfgPath + "/sensorToBottom"))
  {
    float v = fbData.floatData();
    if (v >= 20.0f && v <= 400.0f) { deviceData.user.sensorToBottom = v; changed = true; }
  }
  if (Firebase.getFloat(fbData, cfgPath + "/usableHeight"))
  {
    float v = fbData.floatData();
    if (v >= 10.0f && v < deviceData.user.sensorToBottom) { deviceData.user.usableHeight = v; changed = true; }
  }
  if (Firebase.getInt(fbData, cfgPath + "/tankCapacity"))
  {
    int v = fbData.intData();
    if (v >= 50) { deviceData.user.tankCapacityLiters = (uint16_t)v; changed = true; }
  }
  if (Firebase.getFloat(fbData, cfgPath + "/minWaterLevel"))
  {
    deviceData.user.pumpOnLevel = constrain(fbData.floatData(), 0.0f, 95.0f);
    changed = true;
  }
  if (Firebase.getFloat(fbData, cfgPath + "/maxWaterLevel"))
  {
    deviceData.user.pumpOffLevel = constrain(fbData.floatData(), 5.0f, 100.0f);
    changed = true;
  }
  if (deviceData.user.pumpOnLevel >= deviceData.user.pumpOffLevel)
  {
    deviceData.user.pumpOnLevel = DEFAULT_PUMP_ON_LEVEL;
    deviceData.user.pumpOffLevel = DEFAULT_PUMP_OFF_LEVEL;
  }
  if (Firebase.getBool(fbData, cfgPath + "/dryRunEnabled"))
  {
    deviceData.user.dryRunEnabled = fbData.boolData();
    changed = true;
  }
  if (Firebase.getInt(fbData, cfgPath + "/dryRunTimeoutSec"))
  {
    deviceData.user.dryRunTimeoutSec = (uint16_t)constrain(fbData.intData(), 15, 1800);
    changed = true;
  }
  if (Firebase.getInt(fbData, cfgPath + "/dryRunMinRisePct"))
  {
    deviceData.user.dryRunMinRisePct = (uint8_t)constrain(fbData.intData(), 1, 25);
    changed = true;
  }
  if (Firebase.getInt(fbData, cfgPath + "/dryRunRetryCooldownSec"))
  {
    deviceData.user.dryRunRetryCooldownSec = (uint16_t)constrain(fbData.intData(), 30, 3600);
    changed = true;
  }

  if (changed)
  {
    saveEEPROM();
    Serial.println("[FB] Pulled cloud calibration & Dry Run settings.");
  }
}

void pushLocalConfigToFirebase()
{
  if (!deviceClaimed || !localConfigDirty || !Firebase.ready())
    return;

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

  if (Firebase.updateNode(fbData, deviceBasePath + "/config", cfg))
  {
    localConfigDirty = false;
    Serial.println("[FB] Synced local Web UI config to Firebase.");
  }
}

void syncClaimedDeviceOnConnect()
{
  if (!deviceClaimed || firebaseBootSynced || !Firebase.ready())
    return;

  pullInitialConfigFromFirebase();

  FirebaseJson meta;
  meta.set("deviceId", String(deviceData.factory.deviceId));
  meta.set("hardwareRevision", String(deviceData.factory.hardwareRevision));
  meta.set("firmwareVersion", String(FIRMWARE_VERSION));
  meta.set("apSsid", String(deviceData.factory.apSsid));
  meta.set("WiFi/ssid", String(WiFi.SSID()));
  meta.set("deviceStatus", "online");

  if (Firebase.updateNode(fbData, deviceBasePath, meta))
  {
    firebaseBootSynced = true;
    Serial.println("[FB] Claimed hub metadata synced.");
  }
}

void pushTelemetryToFirebase()
{
  if (!deviceClaimed || !Firebase.ready())
    return;

  if (!telemetryDirty && hasPushedInitialTelemetry && (millis() - lastTelemetryCheckTime < FB_TELEMETRY_CHECK_MS))
    return;
  lastTelemetryCheckTime = millis();
  telemetryDirty = false;

  int currentLevel = (int)round(waterLevelPercent);
  String currentSensorStatus = (faultActive && faultReason == "SENSOR")
      ? "Fault"
      : (sensorInitialized ? "Online" : "Offline");
  String currentDrState = getDryRunStateString();
  uint8_t currentModeVal = (uint8_t)currentMode;

  FirebaseJson delta;
  bool hasChanges = false;

  if (!hasPushedInitialTelemetry)
  {
    // First telemetry snapshot after boot / claim
    delta.set("waterLevel", currentLevel);
    delta.set("motState", pumpRunning);
    delta.set("mode", currentMode == MODE_AUTO ? "auto" : "manual");
    delta.set("lastRunDuration", (int)lastRunDurationSec);
    delta.set("sensorStatus", currentSensorStatus);
    delta.set("fault", faultActive);
    delta.set("faultReason", faultReason);
    delta.set("dryRunState", currentDrState);
    delta.set("dryRunCooldownRemaining", dryRunCooldownRemainingSec);
    delta.set("deviceStatus", "online");
    hasChanges = true;
  }
  else
  {
    // Only push waterLevel when rounded % changes beyond +/-0.7% hysteresis band
    if (lastPushedWaterLevel < 0 ||
        (currentLevel != lastPushedWaterLevel &&
         fabs(waterLevelPercent - (float)lastPushedWaterLevel) >= WATER_LEVEL_HYSTERESIS_PCT))
    {
      delta.set("waterLevel", currentLevel);
      hasChanges = true;
    }

    if (pumpRunning != lastPushedPumpRunning)
    {
      delta.set("motState", pumpRunning);
      hasChanges = true;
    }

    if (currentModeVal != lastPushedMode)
    {
      delta.set("mode", currentMode == MODE_AUTO ? "auto" : "manual");
      hasChanges = true;
    }

    if (lastRunDurationSec != lastPushedLastRunDuration)
    {
      delta.set("lastRunDuration", (int)lastRunDurationSec);
      hasChanges = true;
    }

    if (currentSensorStatus != lastPushedSensorStatus)
    {
      delta.set("sensorStatus", currentSensorStatus);
      hasChanges = true;
    }

    if (faultActive != lastPushedFault)
    {
      delta.set("fault", faultActive);
      hasChanges = true;
    }

    if (faultReason != lastPushedFaultReason)
    {
      delta.set("faultReason", faultReason);
      hasChanges = true;
    }

    if (currentDrState != lastPushedDryRunState)
    {
      delta.set("dryRunState", currentDrState);
      hasChanges = true;
    }

    // Throttle cooldown countdown updates to every 5s (plus immediate start/zero)
    bool cooldownShouldPush =
      (dryRunState == DR_COOLDOWN &&
       (lastPushedCooldownRemaining <= 0 ||
        abs(dryRunCooldownRemainingSec - lastPushedCooldownRemaining) >= 5 ||
        dryRunCooldownRemainingSec == 0)) ||
      (dryRunState != DR_COOLDOWN && lastPushedCooldownRemaining != 0);

    if (cooldownShouldPush)
    {
      delta.set("dryRunCooldownRemaining", dryRunCooldownRemainingSec);
      hasChanges = true;
    }
  }

  // Zero Firebase writes if nothing changed!
  if (!hasChanges)
    return;

  if (Firebase.updateNode(fbData, deviceBasePath, delta))
  {
    if (!hasPushedInitialTelemetry ||
        (currentLevel != lastPushedWaterLevel &&
         fabs(waterLevelPercent - (float)lastPushedWaterLevel) >= WATER_LEVEL_HYSTERESIS_PCT))
    {
      lastPushedWaterLevel = currentLevel;
    }
    lastPushedPumpRunning = pumpRunning;
    lastPushedMode = currentModeVal;
    lastPushedLastRunDuration = lastRunDurationSec;
    lastPushedSensorStatus = currentSensorStatus;
    lastPushedFault = faultActive;
    lastPushedFaultReason = faultReason;
    lastPushedDryRunState = currentDrState;
    if (!hasPushedInitialTelemetry ||
        (dryRunState == DR_COOLDOWN &&
         (lastPushedCooldownRemaining <= 0 ||
          abs(dryRunCooldownRemainingSec - lastPushedCooldownRemaining) >= 5 ||
          dryRunCooldownRemainingSec == 0)) ||
        (dryRunState != DR_COOLDOWN && lastPushedCooldownRemaining != 0))
    {
      lastPushedCooldownRemaining = dryRunCooldownRemainingSec;
    }
    hasPushedInitialTelemetry = true;
  }
}

void handleConfigSyncFromFirebase()
{
  String cfgPath = deviceBasePath + "/config";
  if (!Firebase.getString(fbData, cfgPath + "/update"))
    return;

  if (fbData.stringData() != "save")
    return;

  Serial.println("[FB] Applying calibration & Dry Run config from App...");

  if (Firebase.getFloat(fbData, cfgPath + "/sensorToBottom"))
  {
    float v = fbData.floatData();
    if (v >= 20.0f && v <= 400.0f) deviceData.user.sensorToBottom = v;
  }
  if (Firebase.getFloat(fbData, cfgPath + "/usableHeight"))
  {
    float v = fbData.floatData();
    if (v >= 10.0f && v < deviceData.user.sensorToBottom) deviceData.user.usableHeight = v;
  }
  if (Firebase.getInt(fbData, cfgPath + "/tankCapacity"))
  {
    int v = fbData.intData();
    if (v >= 50) deviceData.user.tankCapacityLiters = (uint16_t)v;
  }
  if (Firebase.getFloat(fbData, cfgPath + "/minWaterLevel"))
  {
    deviceData.user.pumpOnLevel = constrain(fbData.floatData(), 0.0f, 95.0f);
  }
  if (Firebase.getFloat(fbData, cfgPath + "/maxWaterLevel"))
  {
    deviceData.user.pumpOffLevel = constrain(fbData.floatData(), 5.0f, 100.0f);
  }
  if (deviceData.user.pumpOnLevel >= deviceData.user.pumpOffLevel)
  {
    deviceData.user.pumpOnLevel = DEFAULT_PUMP_ON_LEVEL;
    deviceData.user.pumpOffLevel = DEFAULT_PUMP_OFF_LEVEL;
  }

  if (Firebase.getBool(fbData, cfgPath + "/dryRunEnabled"))
    deviceData.user.dryRunEnabled = fbData.boolData();
  if (Firebase.getInt(fbData, cfgPath + "/dryRunTimeoutSec"))
    deviceData.user.dryRunTimeoutSec = (uint16_t)constrain(fbData.intData(), 15, 1800);
  if (Firebase.getInt(fbData, cfgPath + "/dryRunMinRisePct"))
    deviceData.user.dryRunMinRisePct = (uint8_t)constrain(fbData.intData(), 1, 25);
  if (Firebase.getInt(fbData, cfgPath + "/dryRunRetryCooldownSec"))
    deviceData.user.dryRunRetryCooldownSec = (uint16_t)constrain(fbData.intData(), 30, 3600);

  saveEEPROM();
  Firebase.setString(fbData, cfgPath + "/update", "saved");
  logEventToFirebase("Calibration & Dry Run settings synced to Hub EEPROM");
}

void pollCommandsFromFirebase()
{
  if (millis() - lastCommandPollTime < FB_COMMAND_INTERVAL_MS)
    return;
  lastCommandPollTime = millis();

  // 1. Connection Ping-Pong
  if (Firebase.getString(fbData, deviceBasePath + "/connectionTest"))
  {
    if (fbData.stringData() == "PING")
      Firebase.setString(fbData, deviceBasePath + "/connectionTest", "PONG");
  }

  // 2. Clear Fault command
  if (Firebase.getBool(fbData, deviceBasePath + "/clearFault"))
  {
    if (fbData.boolData())
    {
      clearSystemFault("Android App");
      Firebase.setBool(fbData, deviceBasePath + "/clearFault", false);
    }
  }

  // 3. Mode command
  if (Firebase.getString(fbData, deviceBasePath + "/mode"))
  {
    String m = fbData.stringData();
    SystemMode desired = (m == "auto") ? MODE_AUTO : MODE_MANUAL;
    if (desired != currentMode)
    {
      currentMode = desired;
      overrideActive = false;
      saveEEPROM();
      telemetryDirty = true;
    }
  }

  // 4. Motor command
  if (Firebase.getBool(fbData, deviceBasePath + "/motState"))
  {
    bool desiredMotor = fbData.boolData();
    if (desiredMotor && !pumpRunning && !faultActive)
    {
      startPump("App Command");
    }
    else if (!desiredMotor && pumpRunning)
    {
      stopPump("App Command");
    }
  }

  // 5. Calibration & Dry Run Config sync
  handleConfigSyncFromFirebase();

  // 6. OTA Toggle
  if (Firebase.getBool(fbData, deviceBasePath + "/otaEnabled"))
  {
    setOtaState(fbData.boolData());
  }

  // 7. Remote Wi-Fi Scan (for Android Wi-Fi Bottom Sheet)
  if (Firebase.getString(fbData, deviceBasePath + "/refresh"))
  {
    if (fbData.stringData() == "Refreshing")
    {
      Firebase.setString(fbData, deviceBasePath + "/refresh", "Scanning");
      int n = WiFi.scanNetworks();
      FirebaseJson netJson;
      int limit = min(n, 15);
      for (int i = 0; i < limit; i++)
      {
        netJson.set(String(i), WiFi.SSID(i));
      }
      Firebase.setJSON(fbData, deviceBasePath + "/Network", netJson);
      Firebase.setString(fbData, deviceBasePath + "/refresh", "Idle");
    }
  }

  // 8. Remote Wi-Fi Credential Update
  if (Firebase.getString(fbData, deviceBasePath + "/WiFi/ssid"))
  {
    String cloudSsid = fbData.stringData();
    if (cloudSsid.length() > 0 && cloudSsid != String(deviceData.wifi.staSsid))
    {
      String cloudPass = "";
      if (Firebase.getString(fbData, deviceBasePath + "/WiFi/password"))
        cloudPass = fbData.stringData();

      cloudSsid.toCharArray(deviceData.wifi.staSsid, sizeof(deviceData.wifi.staSsid));
      cloudPass.toCharArray(deviceData.wifi.staPassword, sizeof(deviceData.wifi.staPassword));
      saveEEPROM();
      connectHomeWiFi(false);
    }
  }

  // 9. Remote Hub Reboot
  if (Firebase.getString(fbData, deviceBasePath + "/reset"))
  {
    if (fbData.stringData() == "True")
    {
      Firebase.setString(fbData, deviceBasePath + "/reset", "False");
      saveEEPROM();
      delay(300);
      ESP.restart();
    }
  }
}

void updateFirebase()
{
  if (!firebaseInitialized || WiFi.status() != WL_CONNECTED || !Firebase.ready())
    return;

  // Stay strictly in Local-Only mode (and register once under /unclaimed_devices)
  // until an app user claims this serial and creates /devices/<serial>/ownerUid.
  if (!deviceClaimed)
  {
    checkDeviceClaimStatus();
    return;
  }

  syncClaimedDeviceOnConnect();
  pushLocalConfigToFirebase();
  pollCommandsFromFirebase();
  pushTelemetryToFirebase();
}

// ==========================================================
// LOCAL WEB INTERFACE (OFFLINE AP AT 192.168.4.1 & LAN)
// ==========================================================

const char LOCAL_HTML[] PROGMEM = R"rawliteral(
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>FloSync Local Hub</title>
<style>
  :root{--bg:#f4f8fc;--card:#fff;--text:#0f172a;--muted:#64748b;--pri:#00658e;--err:#ba1a1a;--ok:#0d7a4e;--line:#dbe4ee}
  *{box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif}
  body{margin:0;background:var(--bg);color:var(--text);padding:16px}
  .wrap{max-width:460px;margin:0 auto;display:grid;gap:14px}
  .card{background:var(--card);border:1px solid var(--line);border-radius:20px;padding:18px;box-shadow:0 4px 16px rgba(15,23,42,.05)}
  .brand{display:flex;align-items:center;gap:12px}
  .logo{width:46px;height:46px;border-radius:14px;background:linear-gradient(145deg,#1cc5dc,#168bd2,#0752b8);display:flex;align-items:center;justify-content:center}
  h1{margin:0;font-size:24px;background:linear-gradient(90deg,#20c9df,#2394e8,#1458d4);-webkit-background-clip:text;-webkit-text-fill-color:transparent}
  .sub{font-size:12px;color:var(--muted)}
  .level{font-size:48px;font-weight:800;text-align:center;margin:8px 0}
  .meta{display:flex;justify-content:space-between;font-size:13px;color:var(--muted)}
  .row{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:12px}
  button{border:none;border-radius:14px;padding:12px;font-size:14px;font-weight:700;cursor:pointer}
  .btn-pri{background:var(--pri);color:#fff}.btn-err{background:var(--err);color:#fff}.btn-sec{background:#e2edf5;color:var(--text)}
  .alert{background:#ffdad6;color:#410002;padding:12px;border-radius:14px;display:none;font-size:13px;font-weight:600}
  label{display:block;font-size:12px;color:var(--muted);margin-top:10px}
  input{width:100%;padding:10px;border:1px solid var(--line);border-radius:10px;margin-top:4px;font-size:14px}
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <div class="brand">
      <div class="logo">
        <svg viewBox="0 0 48 48" width="30" height="30">
          <g fill="none" stroke="white" stroke-width="2.8" stroke-linecap="round" stroke-linejoin="round">
            <path d="M12 14 Q24 3 36 14"/><path d="M16.5 19 Q24 12 31.5 19"/>
            <path d="M24 20.5 C21 26 15 31 15 36 A9 9 0 0 0 33 36 C33 31 27 26 24 20.5Z"/>
          </g>
        </svg>
      </div>
      <div><h1>FloSync</h1><div class="sub" id="devMeta">Local Hub Controller</div></div>
    </div>
  </div>

  <div class="alert" id="faultBox">
    <div id="faultText"></div>
    <button class="btn-err" style="width:100%;margin-top:8px" onclick="post('/api/clearfault')">Clear Fault</button>
  </div>

  <div class="card">
    <div class="meta"><span id="modeLbl">Mode: AUTO</span><span id="pumpLbl">Pump: OFF</span></div>
    <div class="level" id="lvl">--%</div>
    <div class="meta"><span id="distLbl">Distance: -- cm</span><span id="drLbl">Dry-Run: IDLE</span></div>
    <div class="row">
      <button class="btn-pri" onclick="post('/api/start')">Start Pump</button>
      <button class="btn-err" onclick="post('/api/stop')">Stop Pump</button>
      <button class="btn-sec" onclick="post('/api/mode?set=auto')">Auto Mode</button>
      <button class="btn-sec" onclick="post('/api/mode?set=manual')">Manual Mode</button>
    </div>
  </div>

  <div class="card">
    <strong>Home Wi-Fi Setup (Firebase Sync)</strong>
    <label>Home Wi-Fi SSID (2.4 GHz)<input id="wSsid" placeholder="Enter Wi-Fi name"></label>
    <label>Wi-Fi Password<input id="wPass" type="password" placeholder="Enter password"></label>
    <button class="btn-pri" style="width:100%;margin-top:12px" onclick="saveWifi()">Save & Connect Wi-Fi</button>
  </div>

  <div class="card">
    <strong>Calibration & Dry Run Protection</strong>
    <label>Device PIN<input id="pin" type="password" placeholder="6-digit factory PIN"></label>
    <label>Sensor to Bottom (cm)<input id="sBot" type="number"></label>
    <label>Usable Height (cm)<input id="uHgt" type="number"></label>
    <label>Tank Capacity (Liters)<input id="tCap" type="number"></label>
    <label>Dry Run Check Window (sec)<input id="drSec" type="number"></label>
    <label>Dry Run Min Rise (%)<input id="drRise" type="number"></label>
    <label>Dry Run Retry Cooldown (sec)<input id="drCool" type="number"></label>
    <button class="btn-pri" style="width:100%;margin-top:12px" onclick="saveCfg()">Save Configuration</button>
  </div>
</div>
<script>
async function post(u){await fetch(u,{method:'POST'});refresh();}
async function refresh(){
  const r=await fetch('/api/status');const d=await r.json();
  document.getElementById('devMeta').textContent=d.serial+' • '+d.wifi+' • '+(d.claimed?'Cloud Synced':'Unclaimed (Local)');
  document.getElementById('lvl').textContent=Math.round(d.level)+'%';
  document.getElementById('distLbl').textContent='Distance: '+d.dist.toFixed(1)+' cm';
  document.getElementById('modeLbl').textContent='Mode: '+d.mode;
  document.getElementById('pumpLbl').textContent='Pump: '+(d.pump?'RUNNING':'OFF');
  document.getElementById('drLbl').textContent='Dry-Run: '+d.dryRunState;
  const fb=document.getElementById('faultBox');
  if(d.fault||d.dryRunState==='COOLDOWN'){
    fb.style.display='block';
    document.getElementById('faultText').textContent=d.fault?('FAULT: '+d.faultReason):('Dry-Run Cooldown: retry in '+d.cooldown+'s');
  }else{fb.style.display='none';}
}
async function saveWifi(){
  const s=encodeURIComponent(document.getElementById('wSsid').value);
  const p=encodeURIComponent(document.getElementById('wPass').value);
  await fetch('/api/wifi?ssid='+s+'&pass='+p,{method:'POST'});
  alert('Wi-Fi saved! Hub is connecting...');
}
async function saveCfg(){
  const q=new URLSearchParams({
    pin:document.getElementById('pin').value,
    sb:document.getElementById('sBot').value,
    uh:document.getElementById('uHgt').value,
    cap:document.getElementById('tCap').value,
    drt:document.getElementById('drSec').value,
    drr:document.getElementById('drRise').value,
    drc:document.getElementById('drCool').value
  });
  const res=await fetch('/api/config?'+q.toString(),{method:'POST'});
  alert(await res.text());
}
refresh();setInterval(refresh,2000);
</script>
</body>
</html>
)rawliteral";

void setupWebServer()
{
  server.on("/", HTTP_GET, []() {
    server.send_P(200, "text/html", LOCAL_HTML);
  });

  server.on("/api/status", HTTP_GET, []() {
    String json = "{";
    json += "\"serial\":\"" + String(deviceData.factory.serialNumber) + "\",";
    json += "\"wifi\":\"" + (WiFi.status() == WL_CONNECTED ? WiFi.SSID() : String("Offline AP")) + "\",";
    json += "\"level\":" + String(waterLevelPercent, 1) + ",";
    json += "\"dist\":" + String(filteredDistance, 1) + ",";
    json += "\"mode\":\"" + String(currentMode == MODE_AUTO ? "AUTO" : "MANUAL") + "\",";
    json += "\"pump\":" + String(pumpRunning ? "true" : "false") + ",";
    json += "\"fault\":" + String(faultActive ? "true" : "false") + ",";
    json += "\"faultReason\":\"" + faultReason + "\",";
    json += "\"dryRunState\":\"" + getDryRunStateString() + "\",";
    json += "\"cooldown\":" + String(dryRunCooldownRemainingSec) + ",";
    json += "\"claimed\":" + String(deviceClaimed ? "true" : "false");
    json += "}";
    server.send(200, "application/json", json);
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
    if (server.arg("set") == "auto") currentMode = MODE_AUTO;
    else if (server.arg("set") == "manual") currentMode = MODE_MANUAL;
    overrideActive = false;
    saveEEPROM();
    telemetryDirty = true;
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/clearfault", HTTP_POST, []() {
    clearSystemFault("Local Web UI");
    server.send(200, "text/plain", "Cleared");
  });

  server.on("/api/wifi", HTTP_POST, []() {
    String ssid = server.arg("ssid");
    String pass = server.arg("pass");
    if (ssid.length() == 0)
    {
      server.send(400, "text/plain", "SSID required");
      return;
    }
    ssid.toCharArray(deviceData.wifi.staSsid, sizeof(deviceData.wifi.staSsid));
    pass.toCharArray(deviceData.wifi.staPassword, sizeof(deviceData.wifi.staPassword));
    deviceData.wifi.magic = FLOSYNC_MAGIC;
    deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
    saveEEPROM();
    server.send(200, "text/plain", "Saved");
    connectHomeWiFi(false);
  });

  server.on("/api/config", HTTP_POST, []() {
    if (server.arg("pin") != String(deviceData.factory.devicePin))
    {
      server.send(403, "text/plain", "Invalid Device PIN");
      return;
    }
    if (server.hasArg("sb") && server.arg("sb").toFloat() >= 20.0f)
      deviceData.user.sensorToBottom = server.arg("sb").toFloat();
    if (server.hasArg("uh") && server.arg("uh").toFloat() >= 10.0f)
      deviceData.user.usableHeight = server.arg("uh").toFloat();
    if (server.hasArg("cap") && server.arg("cap").toInt() >= 50)
      deviceData.user.tankCapacityLiters = (uint16_t)server.arg("cap").toInt();
    if (server.hasArg("drt") && server.arg("drt").toInt() >= 15)
      deviceData.user.dryRunTimeoutSec = (uint16_t)server.arg("drt").toInt();
    if (server.hasArg("drr") && server.arg("drr").toInt() >= 1)
      deviceData.user.dryRunMinRisePct = (uint8_t)server.arg("drr").toInt();
    if (server.hasArg("drc") && server.arg("drc").toInt() >= 30)
      deviceData.user.dryRunRetryCooldownSec = (uint16_t)server.arg("drc").toInt();

    saveEEPROM();
    if (deviceClaimed)
      localConfigDirty = true;
    else
      unclaimedRegistered = false; // Refresh unclaimed registration config snapshot
    server.send(200, "text/plain", "Configuration Saved!");
  });

  server.begin();
  Serial.println("[HTTP] Local web server listening on port 80.");
}

// ==========================================================
// SETUP & LOOP
// ==========================================================

void setup()
{
  Serial.begin(115200);
  delay(200);

  pinMode(PIN_TRIG, OUTPUT);
  pinMode(PIN_ECHO, INPUT);
  pinMode(PIN_START_RELAY, OUTPUT);
  pinMode(PIN_STOP_RELAY, OUTPUT);
  pinMode(PIN_BUTTON, INPUT_PULLUP);
  pinMode(PIN_LED_RED, OUTPUT);
  pinMode(PIN_LED_GREEN, OUTPUT);
  pinMode(PIN_LED_BLUE, OUTPUT);

  digitalWrite(PIN_START_RELAY, LOW);
  digitalWrite(PIN_STOP_RELAY, LOW);

  loadEEPROM();

  // Power-restore safety check: ensure pump is safely OFF after unexpected outage
  if (deviceData.runtime.lastPumpRunning)
  {
    Serial.println("[SAFETY] Power restored after active run -> sending safe STOP pulse.");
    digitalWrite(PIN_STOP_RELAY, HIGH);
    delay(RELAY_PULSE_MS);
    digitalWrite(PIN_STOP_RELAY, LOW);
    deviceData.runtime.lastPumpRunning = false;
    saveEEPROM();
  }

  // STA-first Wi-Fi with automatic offline AP fallback
  connectHomeWiFi(true);
  setupWebServer();
}

void loop()
{
  updateRelayPulses();
  updateButton();
  updateSmartConfig();
  updateSensor();
  updateDryRunProtection();
  updateAutomation();
  updateWiFiConnectivity();
  updateFirebase();
  server.handleClient();

  if (otaEnabled && WiFi.status() == WL_CONNECTED)
  {
    ArduinoOTA.handle();
  }

  if (millis() - lastRuntimeSave >= RUNTIME_SAVE_INTERVAL_MS)
  {
    lastRuntimeSave = millis();
    if (pumpRunning)
    {
      deviceData.runtime.totalPumpRuntimeSeconds += 60;
      saveEEPROM();
    }
  }

  updateStatusLED();
  yield();
}
