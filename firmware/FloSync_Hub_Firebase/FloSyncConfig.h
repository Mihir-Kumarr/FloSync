#ifndef FLOSYNC_CONFIG_H
#define FLOSYNC_CONFIG_H

#include <Arduino.h>

// ==========================================================
// EEPROM SETTINGS
// ==========================================================

#define FLOSYNC_EEPROM_SIZE 1024
#define FLOSYNC_MAGIC 0x46534C31UL
#define FLOSYNC_CONFIG_VERSION 2

// ==========================================================
// FACTORY DATA (Permanent identity — layout unchanged from v1)
// ==========================================================

struct FactoryData
{
  uint32_t magic;
  uint16_t version;

  // Unique FloSync device identifier (e.g., FS-26-000184)
  char deviceId[24];

  // Manufacturing serial number — also used as Firebase node /devices/<serialNumber>
  char serialNumber[24];

  // Unique fallback WiFi AP name (e.g., FloSync-000184)
  char apSsid[33];

  // Unique fallback WiFi AP password
  char apPassword[65];

  // Local web settings PIN
  char devicePin[16];

  // Hardware revision
  char hardwareRevision[12];

  // Reserved for future factory fields
  uint8_t reserved[16];
};

// ==========================================================
// USER CONFIGURATION (Synced with Android App & Local Web UI)
// ==========================================================

struct UserConfig
{
  uint32_t magic;
  uint16_t version;

  // Standardized tank geometry
  float sensorToBottom;
  float usableHeight;
  uint16_t tankCapacityLiters;

  // Auto-mode thresholds (%)
  float pumpOnLevel;
  float pumpOffLevel;

  // Configurable Dry Run Protection (Stop -> Cooldown -> 1x Auto-Retry -> Fault Lock)
  bool dryRunEnabled;
  uint16_t dryRunTimeoutSec;
  uint8_t dryRunMinRisePct;
  uint16_t dryRunRetryCooldownSec;

  // Auto-Mode Fail-Safe: auto re-enable AUTO mode after N minutes in MANUAL (0 = disabled)
  uint16_t autoResumeMinutes;
  uint8_t autoResumeConfigured;

  // Motor unit type: 0 = SUBMERSIBLE (Dual-Relay pulse), 1 = NORMAL (IN1 direct latch)
  uint8_t motorType;
  uint8_t motorTypeConfigured;

  // Reserved (exact same struct size as v2)
  uint8_t reserved[11];
};

// ==========================================================
// HOME WI-FI CREDENTIALS (STA-First + Offline AP Fallback)
// ==========================================================

struct WiFiConfig
{
  uint32_t magic;
  uint16_t version;

  char staSsid[33];
  char staPassword[65];

  uint8_t reserved[16];
};

// ==========================================================
// RUNTIME DATA (Persisted across reboots / power outages)
// ==========================================================

struct RuntimeData
{
  uint32_t magic;
  uint16_t version;

  bool lastPumpRunning;
  uint8_t lastMode; // 0 = AUTO, 1 = MANUAL

  uint32_t totalPumpStarts;
  uint32_t totalPumpRuntimeSeconds;
  uint32_t lastRunDurationSec;

  uint8_t reserved[16];
};

// ==========================================================
// COMPLETE EEPROM LAYOUT (v2)
// ==========================================================

struct FloSyncEEPROM
{
  FactoryData factory;
  UserConfig user;
  WiFiConfig wifi;
  RuntimeData runtime;
};

// ==========================================================
// DEFAULT CALIBRATION & DRY RUN PROTECTION VALUES
// ==========================================================

#define DEFAULT_SENSOR_TO_BOTTOM_CM     100.0f
#define DEFAULT_USABLE_HEIGHT_CM        90.0f
#define DEFAULT_TANK_CAPACITY_LITERS    1000

#define DEFAULT_PUMP_ON_LEVEL           30.0f
#define DEFAULT_PUMP_OFF_LEVEL          90.0f

#define DEFAULT_DRY_RUN_ENABLED         true
#define DEFAULT_DRY_RUN_TIMEOUT_SEC     60
#define DEFAULT_DRY_RUN_MIN_RISE_PCT    2
#define DEFAULT_DRY_RUN_COOLDOWN_SEC    300
#define DEFAULT_AUTO_RESUME_MINUTES     120  // Auto re-enable Auto Mode after 2 hours

#define MOTOR_TYPE_VAL_SUBMERSIBLE      0
#define MOTOR_TYPE_VAL_NORMAL           1

#define DEFAULT_HARDWARE_REVISION       "REV-B"

// ==========================================================
// WEEKLY SCHEDULER EEPROM STORAGE (Offset 600 — Non-Breaking)
// ==========================================================
#define FLOSYNC_SCHEDULE_EEPROM_OFFSET  600
#define FLOSYNC_SCHEDULE_MAGIC          0x46535331UL
#define FLOSYNC_MAX_SCHEDULES           6

enum ScheduleStopMode : uint8_t
{
  SCHED_STOP_SENSOR = 0, // Stop automatically via ultrasonic tank-full autocut
  SCHED_STOP_TIME   = 1  // Stop at endHour:endMin
};

struct ScheduleSlot
{
  uint8_t enabled;     // 0 = off, 1 = on
  uint8_t daysMask;    // Bit 0=Sun, 1=Mon, 2=Tue, 3=Wed, 4=Thu, 5=Fri, 6=Sat
  uint8_t startHour;   // 0..23
  uint8_t startMin;    // 0..59
  uint8_t stopMode;    // 0 = SENSOR, 1 = TIME
  uint8_t endHour;     // 0..23
  uint8_t endMin;      // 0..59
  uint8_t reserved;
};

struct ScheduleTable
{
  uint32_t magic;
  uint16_t version;
  uint16_t reserved;
  ScheduleSlot slots[FLOSYNC_MAX_SCHEDULES];
};
//hello
#endif
