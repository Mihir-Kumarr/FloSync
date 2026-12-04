/*
   ==========================================================================
                  FloSync Interactive Provisioner (v2.1)
   ==========================================================================

   Board:
     LOLIN(WEMOS) D1 mini / ESP8266

   Purpose:
     Full interactive Serial Monitor (115200 baud) factory provisioning &
     device editor for FloSync Single-Hub Wired Units.

   Features:
     1. Quick Provision New Unit (auto-generate identity + optional edit)
     2. Edit Factory Identity (Device ID, Serial Number, Hardware Rev,
        Fallback AP SSID & Password, Local Web Settings PIN)
     3. Edit Home Wi-Fi Credentials (STA SSID & Password, or CLEAR)
     4. Edit Tank Calibration & Auto Levels (Sensor-to-Bottom, Usable Height,
        Tank Capacity, Auto ON/OFF %)
     5. Edit Dry Run Protection (Enable/Disable, Check Window, Min Rise %,
        Auto-Retry Cooldown)
     6. Edit Default Boot Mode & Reset Runtime Counters
     7. Show Complete Stored Configuration (all 4 EEPROM blocks)
     8. Print Wi-Fi QR Payload & Printable Box Label
     9. Deep EEPROM Integrity Verification
    10. Factory Wipe EEPROM (confirmed)

   Tip:
     In every edit prompt, simply press ENTER to keep the current value.
*/

#include <Arduino.h>
#include <EEPROM.h>
#include "FloSyncConfig.h"

FloSyncEEPROM deviceData;

#define SERIAL_BAUD 115200

// ==========================================================
// SERIAL INPUT HELPERS
// ==========================================================

void clearSerialInput()
{
  delay(20);
  while (Serial.available())
    Serial.read();
}

String readLine()
{
  String input = "";
  while (true)
  {
    if (Serial.available())
    {
      char c = Serial.read();
      if (c == '\r')
        continue;
      if (c == '\n')
      {
        Serial.println();
        return input;
      }
      input += c;
      Serial.print(c);
    }
    yield();
  }
}

char readYesNo()
{
  clearSerialInput();
  while (true)
  {
    if (Serial.available())
    {
      char c = Serial.read();
      if (c == '\r' || c == '\n')
        continue;
      c = toupper(c);
      Serial.println(c);
      if (c == 'Y' || c == 'N')
        return c;
    }
    yield();
  }
}

String generatePassword(uint8_t length)
{
  const char chars[] =
    "ABCDEFGHJKLMNPQRSTUVWXYZ"
    "abcdefghijkmnopqrstuvwxyz"
    "23456789";
  const uint8_t charCount = sizeof(chars) - 1;
  String result = "";
  for (uint8_t i = 0; i < length; i++)
  {
    result += chars[random(charCount)];
  }
  return result;
}

String generatePIN()
{
  uint32_t pin = random(100000, 1000000);
  char buffer[7];
  snprintf(buffer, sizeof(buffer), "%06lu", (unsigned long)pin);
  return String(buffer);
}

void promptStringField(
  const char* label,
  char* targetBuf,
  size_t bufSize,
  bool allowClear,
  bool allowGenPass,
  bool allowGenPin
)
{
  Serial.print(label);
  Serial.print(" [current: ");
  Serial.print(strlen(targetBuf) > 0 ? targetBuf : "(empty)");
  Serial.print("]");
  if (allowClear) Serial.print(" (type CLEAR to erase)");
  if (allowGenPass) Serial.print(" (type GEN for random 12-char)");
  if (allowGenPin) Serial.print(" (type GEN for random 6-digit)");
  Serial.println(":");
  Serial.print("> ");

  clearSerialInput();
  String val = readLine();
  val.trim();

  if (val.length() == 0)
  {
    Serial.println("  -> Kept existing value.");
    return;
  }

  if (allowClear && val.equalsIgnoreCase("CLEAR"))
  {
    targetBuf[0] = '\0';
    Serial.println("  -> Cleared.");
    return;
  }

  if (allowGenPass && val.equalsIgnoreCase("GEN"))
  {
    String gen = generatePassword(12);
    gen.toCharArray(targetBuf, bufSize);
    Serial.print("  -> Generated: ");
    Serial.println(targetBuf);
    return;
  }

  if (allowGenPin && val.equalsIgnoreCase("GEN"))
  {
    String gen = generatePIN();
    gen.toCharArray(targetBuf, bufSize);
    Serial.print("  -> Generated: ");
    Serial.println(targetBuf);
    return;
  }

  val.toCharArray(targetBuf, bufSize);
  Serial.print("  -> Updated to: ");
  Serial.println(targetBuf);
}

float promptFloatField(const char* label, float currentVal, float minVal, float maxVal)
{
  while (true)
  {
    Serial.print(label);
    Serial.print(" [current: ");
    Serial.print(currentVal, 1);
    Serial.print(", range ");
    Serial.print(minVal, 0);
    Serial.print("-");
    Serial.print(maxVal, 0);
    Serial.println("]:");
    Serial.print("> ");

    clearSerialInput();
    String val = readLine();
    val.trim();

    if (val.length() == 0)
    {
      Serial.println("  -> Kept existing value.");
      return currentVal;
    }

    float parsed = val.toFloat();
    if (parsed >= minVal && parsed <= maxVal)
    {
      Serial.print("  -> Updated to: ");
      Serial.println(parsed, 1);
      return parsed;
    }
    Serial.println("  [ERROR] Out of valid range. Try again or press ENTER to keep.");
  }
}

long promptIntField(const char* label, long currentVal, long minVal, long maxVal)
{
  while (true)
  {
    Serial.print(label);
    Serial.print(" [current: ");
    Serial.print(currentVal);
    Serial.print(", range ");
    Serial.print(minVal);
    Serial.print("-");
    Serial.print(maxVal);
    Serial.println("]:");
    Serial.print("> ");

    clearSerialInput();
    String val = readLine();
    val.trim();

    if (val.length() == 0)
    {
      Serial.println("  -> Kept existing value.");
      return currentVal;
    }

    long parsed = val.toInt();
    if (parsed >= minVal && parsed <= maxVal)
    {
      Serial.print("  -> Updated to: ");
      Serial.println(parsed);
      return parsed;
    }
    Serial.println("  [ERROR] Out of valid range. Try again or press ENTER to keep.");
  }
}

bool promptBoolField(const char* label, bool currentVal)
{
  Serial.print(label);
  Serial.print(" [current: ");
  Serial.print(currentVal ? "ENABLED" : "DISABLED");
  Serial.println("] (Y / N / ENTER to keep):");
  Serial.print("> ");

  clearSerialInput();
  String val = readLine();
  val.trim();
  if (val.length() == 0)
  {
    Serial.println("  -> Kept existing value.");
    return currentVal;
  }
  if (val.equalsIgnoreCase("Y") || val.equalsIgnoreCase("YES") || val == "1")
  {
    Serial.println("  -> ENABLED");
    return true;
  }
  if (val.equalsIgnoreCase("N") || val.equalsIgnoreCase("NO") || val == "0")
  {
    Serial.println("  -> DISABLED");
    return false;
  }
  Serial.println("  -> Unrecognized input; kept existing value.");
  return currentVal;
}

// ==========================================================
// EEPROM READ / WRITE / VERIFY / DEFAULTS
// ==========================================================

void initAllDefaults(uint32_t unitNumber)
{
  memset(&deviceData, 0, sizeof(deviceData));

  deviceData.factory.magic = FLOSYNC_MAGIC;
  deviceData.factory.version = FLOSYNC_CONFIG_VERSION;
  snprintf(deviceData.factory.deviceId, sizeof(deviceData.factory.deviceId),
           "FS-26-%06lu", (unsigned long)unitNumber);
  snprintf(deviceData.factory.serialNumber, sizeof(deviceData.factory.serialNumber),
           "260918%06lu", (unsigned long)unitNumber);
  snprintf(deviceData.factory.apSsid, sizeof(deviceData.factory.apSsid),
           "FloSync-%06lu", (unsigned long)unitNumber);

  String password = generatePassword(12);
  password.toCharArray(deviceData.factory.apPassword, sizeof(deviceData.factory.apPassword));

  String pin = generatePIN();
  pin.toCharArray(deviceData.factory.devicePin, sizeof(deviceData.factory.devicePin));

  snprintf(deviceData.factory.hardwareRevision, sizeof(deviceData.factory.hardwareRevision),
           "%s", DEFAULT_HARDWARE_REVISION);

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

  deviceData.wifi.magic = FLOSYNC_MAGIC;
  deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
  deviceData.wifi.staSsid[0] = '\0';
  deviceData.wifi.staPassword[0] = '\0';

  deviceData.runtime.magic = FLOSYNC_MAGIC;
  deviceData.runtime.version = FLOSYNC_CONFIG_VERSION;
  deviceData.runtime.lastPumpRunning = false;
  deviceData.runtime.lastMode = 0; // AUTO
  deviceData.runtime.totalPumpStarts = 0;
  deviceData.runtime.totalPumpRuntimeSeconds = 0;
  deviceData.runtime.lastRunDurationSec = 0;
}

bool loadExistingEEPROM()
{
  EEPROM.begin(FLOSYNC_EEPROM_SIZE);
  EEPROM.get(0, deviceData);

  if (deviceData.factory.magic != FLOSYNC_MAGIC)
  {
    Serial.println("[ERROR] No valid FloSync EEPROM found. Run option 1 (Quick Provision) first.");
    return false;
  }

  // Auto-upgrade headers if migrating from v1
  if (deviceData.user.magic != FLOSYNC_MAGIC || deviceData.user.version < FLOSYNC_CONFIG_VERSION)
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
  if (deviceData.wifi.magic != FLOSYNC_MAGIC)
  {
    memset(&deviceData.wifi, 0, sizeof(deviceData.wifi));
    deviceData.wifi.magic = FLOSYNC_MAGIC;
    deviceData.wifi.version = FLOSYNC_CONFIG_VERSION;
  }
  if (deviceData.runtime.magic != FLOSYNC_MAGIC)
  {
    memset(&deviceData.runtime, 0, sizeof(deviceData.runtime));
    deviceData.runtime.magic = FLOSYNC_MAGIC;
    deviceData.runtime.version = FLOSYNC_CONFIG_VERSION;
  }
  deviceData.factory.version = FLOSYNC_CONFIG_VERSION;
  return true;
}

bool verifyEEPROMMatchesMemory()
{
  FloSyncEEPROM verifyData;
  EEPROM.get(0, verifyData);
  return memcmp(&verifyData, &deviceData, sizeof(FloSyncEEPROM)) == 0;
}

bool commitAndVerifyEEPROM()
{
  Serial.println();
  Serial.println("Save changes to EEPROM? (Y/N)");
  if (readYesNo() != 'Y')
  {
    Serial.println("[CANCELLED] EEPROM was not modified.");
    return false;
  }

  EEPROM.begin(FLOSYNC_EEPROM_SIZE);
  EEPROM.put(0, deviceData);
  if (!EEPROM.commit())
  {
    Serial.println("[ERROR] EEPROM commit failed!");
    return false;
  }

  if (!verifyEEPROMMatchesMemory())
  {
    Serial.println("[ERROR] Byte-for-byte EEPROM verification FAILED!");
    return false;
  }

  Serial.println("[OK] EEPROM saved and verified cleanly.");
  return true;
}

// ==========================================================
// DISPLAY & LABEL PRINTING
// ==========================================================

void printCompleteConfiguration()
{
  float fullClearance = deviceData.user.sensorToBottom - deviceData.user.usableHeight;

  Serial.println();
  Serial.println("================================================");
  Serial.println("         FLOSYNC COMPLETE CONFIGURATION         ");
  Serial.println("================================================");
  Serial.println("[1. FACTORY IDENTITY]");
  Serial.print("  Device ID         : "); Serial.println(deviceData.factory.deviceId);
  Serial.print("  Serial Number     : "); Serial.println(deviceData.factory.serialNumber);
  Serial.print("  Hardware Revision : "); Serial.println(deviceData.factory.hardwareRevision);
  Serial.print("  Fallback AP SSID  : "); Serial.println(deviceData.factory.apSsid);
  Serial.print("  Fallback AP Pass  : "); Serial.println(deviceData.factory.apPassword);
  Serial.print("  Local Web PIN     : "); Serial.println(deviceData.factory.devicePin);
  Serial.println();
  Serial.println("[2. HOME WI-FI (STA)]");
  Serial.print("  Home Wi-Fi SSID   : ");
  Serial.println(strlen(deviceData.wifi.staSsid) > 0 ? deviceData.wifi.staSsid : "(not set -> boots to Local AP)");
  Serial.print("  Home Wi-Fi Pass   : ");
  Serial.println(strlen(deviceData.wifi.staPassword) > 0 ? deviceData.wifi.staPassword : "(empty)");
  Serial.println();
  Serial.println("[3. TANK CALIBRATION & AUTO LEVELS]");
  Serial.print("  Sensor to Bottom  : "); Serial.print(deviceData.user.sensorToBottom, 1); Serial.println(" cm");
  Serial.print("  Usable Height     : "); Serial.print(deviceData.user.usableHeight, 1); Serial.println(" cm");
  Serial.print("  Full Clearance    : "); Serial.print(fullClearance, 1); Serial.println(" cm (derived)");
  Serial.print("  Tank Capacity     : "); Serial.print(deviceData.user.tankCapacityLiters); Serial.println(" Liters");
  Serial.print("  Auto Pump ON / OFF: "); Serial.print(deviceData.user.pumpOnLevel, 0);
  Serial.print("% / "); Serial.print(deviceData.user.pumpOffLevel, 0); Serial.println("%");
  Serial.println();
  Serial.println("[4. DRY RUN PROTECTION]");
  Serial.print("  Status            : "); Serial.println(deviceData.user.dryRunEnabled ? "ENABLED" : "DISABLED");
  Serial.print("  Check Window      : "); Serial.print(deviceData.user.dryRunTimeoutSec); Serial.println(" sec");
  Serial.print("  Min Water Rise    : "); Serial.print(deviceData.user.dryRunMinRisePct); Serial.println(" %");
  Serial.print("  Retry Cooldown    : "); Serial.print(deviceData.user.dryRunRetryCooldownSec); Serial.println(" sec (1x auto-retry)");
  Serial.println();
  Serial.println("[5. RUNTIME STATE]");
  Serial.print("  Default Boot Mode : "); Serial.println(deviceData.runtime.lastMode == 1 ? "MANUAL" : "AUTO");
  Serial.print("  Total Pump Starts : "); Serial.println(deviceData.runtime.totalPumpStarts);
  Serial.print("  Total Runtime     : "); Serial.print(deviceData.runtime.totalPumpRuntimeSeconds); Serial.println(" sec");
  Serial.print("  Last Run Duration : "); Serial.print(deviceData.runtime.lastRunDurationSec); Serial.println(" sec");
  Serial.println("================================================");
}

void printQRAndLabel()
{
  Serial.println();
  Serial.println("================================================");
  Serial.println("            DEVICE BOX LABEL SUMMARY            ");
  Serial.println("================================================");
  Serial.print("  FloSync Hub ("); Serial.print(deviceData.factory.hardwareRevision); Serial.println(")");
  Serial.print("  Device ID     : "); Serial.println(deviceData.factory.deviceId);
  Serial.print("  App Serial #  : "); Serial.println(deviceData.factory.serialNumber);
  Serial.print("  Local AP SSID : "); Serial.println(deviceData.factory.apSsid);
  Serial.print("  Local AP Pass : "); Serial.println(deviceData.factory.apPassword);
  Serial.print("  Settings PIN  : "); Serial.println(deviceData.factory.devicePin);
  Serial.println("------------------------------------------------");
  Serial.println("  Wi-Fi QR Payload:");
  Serial.print("  WIFI:T:WPA;S:");
  Serial.print(deviceData.factory.apSsid);
  Serial.print(";P:");
  Serial.print(deviceData.factory.apPassword);
  Serial.println(";;");
  Serial.println("================================================");
}

// ==========================================================
// INTERACTIVE EDIT FLOWS
// ==========================================================

void editFactoryIdentityFields()
{
  Serial.println();
  Serial.println("--- EDIT FACTORY IDENTITY (Enter = keep) ---");
  promptStringField("Device ID", deviceData.factory.deviceId, sizeof(deviceData.factory.deviceId), false, false, false);
  promptStringField("Serial Number (Firebase key)", deviceData.factory.serialNumber, sizeof(deviceData.factory.serialNumber), false, false, false);
  promptStringField("Hardware Revision", deviceData.factory.hardwareRevision, sizeof(deviceData.factory.hardwareRevision), false, false, false);
  promptStringField("Fallback AP SSID", deviceData.factory.apSsid, sizeof(deviceData.factory.apSsid), false, false, false);
  promptStringField("Fallback AP Password (min 8 chars)", deviceData.factory.apPassword, sizeof(deviceData.factory.apPassword), false, true, false);
  promptStringField("Local Web Settings PIN", deviceData.factory.devicePin, sizeof(deviceData.factory.devicePin), false, false, true);

  if (strlen(deviceData.factory.apPassword) < 8)
  {
    Serial.println("[WARN] AP Password < 8 chars is rejected by WPA2. Auto-generating 12-char password.");
    generatePassword(12).toCharArray(deviceData.factory.apPassword, sizeof(deviceData.factory.apPassword));
  }
}

void editHomeWifiFields()
{
  Serial.println();
  Serial.println("--- EDIT HOME WI-FI CREDENTIALS (Enter = keep) ---");
  promptStringField("Home Wi-Fi SSID (2.4 GHz)", deviceData.wifi.staSsid, sizeof(deviceData.wifi.staSsid), true, false, false);
  if (strlen(deviceData.wifi.staSsid) == 0)
  {
    deviceData.wifi.staPassword[0] = '\0';
    Serial.println("  -> Home Wi-Fi password also cleared.");
  }
  else
  {
    promptStringField("Home Wi-Fi Password", deviceData.wifi.staPassword, sizeof(deviceData.wifi.staPassword), true, false, false);
  }
}

void editTankCalibrationFields()
{
  Serial.println();
  Serial.println("--- EDIT TANK CALIBRATION & AUTO LEVELS (Enter = keep) ---");
  deviceData.user.sensorToBottom = promptFloatField("Sensor-to-Bottom Distance (cm)", deviceData.user.sensorToBottom, 20.0f, 400.0f);

  float maxUsable = deviceData.user.sensorToBottom - 5.0f;
  if (deviceData.user.usableHeight > maxUsable)
    deviceData.user.usableHeight = maxUsable;
  deviceData.user.usableHeight = promptFloatField("Usable Tank Height (cm)", deviceData.user.usableHeight, 10.0f, maxUsable);

  deviceData.user.tankCapacityLiters = (uint16_t)promptIntField("Tank Capacity (Liters)", deviceData.user.tankCapacityLiters, 50, 50000);
  deviceData.user.pumpOnLevel = promptFloatField("Auto Pump ON Level (%)", deviceData.user.pumpOnLevel, 0.0f, 95.0f);

  float minOff = deviceData.user.pumpOnLevel + 5.0f;
  if (minOff > 100.0f) minOff = 100.0f;
  if (deviceData.user.pumpOffLevel < minOff)
    deviceData.user.pumpOffLevel = minOff;
  deviceData.user.pumpOffLevel = promptFloatField("Auto Pump OFF Level (%)", deviceData.user.pumpOffLevel, minOff, 100.0f);
}

void editDryRunFields()
{
  Serial.println();
  Serial.println("--- EDIT DRY RUN PROTECTION (Enter = keep) ---");
  deviceData.user.dryRunEnabled = promptBoolField("Dry Run Protection", deviceData.user.dryRunEnabled);
  deviceData.user.dryRunTimeoutSec = (uint16_t)promptIntField("Check Window (seconds)", deviceData.user.dryRunTimeoutSec, 15, 1800);
  deviceData.user.dryRunMinRisePct = (uint8_t)promptIntField("Minimum Water Level Rise (%)", deviceData.user.dryRunMinRisePct, 1, 25);
  deviceData.user.dryRunRetryCooldownSec = (uint16_t)promptIntField("Auto-Retry Cooldown (seconds)", deviceData.user.dryRunRetryCooldownSec, 30, 3600);
}

void editRuntimeAndModeFields()
{
  Serial.println();
  Serial.println("--- EDIT BOOT MODE & RUNTIME STATS ---");
  Serial.print("Default Boot Mode [current: ");
  Serial.print(deviceData.runtime.lastMode == 1 ? "MANUAL" : "AUTO");
  Serial.println("] — Enter 0 for AUTO, 1 for MANUAL (or ENTER to keep):");
  Serial.print("> ");
  clearSerialInput();
  String modeIn = readLine();
  modeIn.trim();
  if (modeIn == "0") deviceData.runtime.lastMode = 0;
  else if (modeIn == "1") deviceData.runtime.lastMode = 1;

  Serial.println("Reset pump start counter, runtime totals, and lastPumpRunning flag? (Y/N)");
  if (readYesNo() == 'Y')
  {
    deviceData.runtime.lastPumpRunning = false;
    deviceData.runtime.totalPumpStarts = 0;
    deviceData.runtime.totalPumpRuntimeSeconds = 0;
    deviceData.runtime.lastRunDurationSec = 0;
    Serial.println("  -> Runtime counters cleared.");
  }
}

// ==========================================================
// MENU ACTIONS
// ==========================================================

void actionQuickProvisionNewUnit()
{
  Serial.println();
  Serial.println("================================================");
  Serial.println("           QUICK PROVISION NEW UNIT             ");
  Serial.println("================================================");
  Serial.println("Enter numeric unit number (1 - 999999), e.g. 184:");
  Serial.print("> ");

  clearSerialInput();
  String input = readLine();
  input.trim();

  if (input.length() == 0)
  {
    Serial.println("[ERROR] Cancelled — no unit number entered.");
    return;
  }

  for (uint16_t i = 0; i < input.length(); i++)
  {
    if (!isDigit(input[i]))
    {
      Serial.println("[ERROR] Unit number must contain digits only.");
      return;
    }
  }

  uint32_t unitNumber = input.toInt();
  if (unitNumber < 1 || unitNumber > 999999)
  {
    Serial.println("[ERROR] Unit number must be between 1 and 999999.");
    return;
  }

  randomSeed(micros() ^ ESP.getCycleCount() ^ analogRead(A0));
  initAllDefaults(unitNumber);
  printCompleteConfiguration();

  Serial.println("Customize identity, Wi-Fi, tank, or dry-run values before saving? (Y/N)");
  if (readYesNo() == 'Y')
  {
    editFactoryIdentityFields();
    editHomeWifiFields();
    editTankCalibrationFields();
    editDryRunFields();
    printCompleteConfiguration();
  }

  if (commitAndVerifyEEPROM())
  {
    printQRAndLabel();
    Serial.println("[DONE] Unit provisioned! Flash FloSync_Hub_Firebase.ino next.");
  }
}

void actionVerifyIntegrity()
{
  FloSyncEEPROM saved;
  EEPROM.begin(FLOSYNC_EEPROM_SIZE);
  EEPROM.get(0, saved);

  bool ok = true;
  if (saved.factory.magic != FLOSYNC_MAGIC || saved.factory.version != FLOSYNC_CONFIG_VERSION) ok = false;
  if (saved.user.magic != FLOSYNC_MAGIC || saved.user.version != FLOSYNC_CONFIG_VERSION) ok = false;
  if (saved.wifi.magic != FLOSYNC_MAGIC || saved.wifi.version != FLOSYNC_CONFIG_VERSION) ok = false;
  if (saved.runtime.magic != FLOSYNC_MAGIC || saved.runtime.version != FLOSYNC_CONFIG_VERSION) ok = false;
  if (strlen(saved.factory.deviceId) == 0 || strlen(saved.factory.serialNumber) == 0) ok = false;
  if (strlen(saved.factory.apSsid) == 0 || strlen(saved.factory.apPassword) < 8) ok = false;
  if (saved.user.sensorToBottom < 20.0f || saved.user.usableHeight < 10.0f || saved.user.usableHeight >= saved.user.sensorToBottom) ok = false;
  if (saved.user.pumpOnLevel >= saved.user.pumpOffLevel) ok = false;

  Serial.println();
  if (ok)
  {
    Serial.println("[OK] EEPROM v2 integrity check PASSED.");
    Serial.print("     Device ID : "); Serial.println(saved.factory.deviceId);
    Serial.print("     Serial    : "); Serial.println(saved.factory.serialNumber);
    Serial.print("     Home Wi-Fi: "); Serial.println(strlen(saved.wifi.staSsid) > 0 ? saved.wifi.staSsid : "(Local AP mode)");
  }
  else
  {
    Serial.println("[ERROR] EEPROM integrity check FAILED or unprovisioned.");
  }
}

void actionFactoryWipe()
{
  Serial.println();
  Serial.println("[WARNING] This will erase ALL 1024 bytes of FloSync EEPROM!");
  Serial.println("Type WIPE to confirm (anything else cancels):");
  Serial.print("> ");

  clearSerialInput();
  String confirm = readLine();
  confirm.trim();

  if (confirm != "WIPE")
  {
    Serial.println("[CANCELLED] EEPROM untouched.");
    return;
  }

  EEPROM.begin(FLOSYNC_EEPROM_SIZE);
  for (int i = 0; i < FLOSYNC_EEPROM_SIZE; i++)
  {
    EEPROM.write(i, 0xFF);
  }
  EEPROM.commit();
  Serial.println("[DONE] EEPROM completely wiped.");
}

// ==========================================================
// MAIN MENU
// ==========================================================

void printMenu()
{
  Serial.println();
  Serial.println("================================================");
  Serial.println("      FLOSYNC INTERACTIVE PROVISIONER v2.1      ");
  Serial.println("================================================");
  Serial.println(" 1. Quick Provision New Unit (Auto + Optional Edit)");
  Serial.println(" 2. Edit Factory Identity (ID, Serial, Rev, AP, PIN)");
  Serial.println(" 3. Edit Home Wi-Fi Credentials (STA SSID / Pass)");
  Serial.println(" 4. Edit Tank Calibration & Auto ON/OFF Levels");
  Serial.println(" 5. Edit Dry Run Protection Settings");
  Serial.println(" 6. Edit Boot Mode & Reset Runtime Stats");
  Serial.println(" 7. Show Complete Stored Configuration");
  Serial.println(" 8. Print Wi-Fi QR Payload & Box Label");
  Serial.println(" 9. Verify EEPROM Integrity");
  Serial.println(" 0. Factory Wipe EEPROM");
  Serial.println("------------------------------------------------");
  Serial.print("Select option (0-9): ");
}

void handleMenu()
{
  if (!Serial.available())
    return;

  String line = readLine();
  line.trim();
  if (line.length() == 0)
    return;

  if (line == "1")
  {
    actionQuickProvisionNewUnit();
  }
  else if (line == "2")
  {
    if (loadExistingEEPROM())
    {
      editFactoryIdentityFields();
      commitAndVerifyEEPROM();
    }
  }
  else if (line == "3")
  {
    if (loadExistingEEPROM())
    {
      editHomeWifiFields();
      commitAndVerifyEEPROM();
    }
  }
  else if (line == "4")
  {
    if (loadExistingEEPROM())
    {
      editTankCalibrationFields();
      commitAndVerifyEEPROM();
    }
  }
  else if (line == "5")
  {
    if (loadExistingEEPROM())
    {
      editDryRunFields();
      commitAndVerifyEEPROM();
    }
  }
  else if (line == "6")
  {
    if (loadExistingEEPROM())
    {
      editRuntimeAndModeFields();
      commitAndVerifyEEPROM();
    }
  }
  else if (line == "7")
  {
    if (loadExistingEEPROM())
    {
      printCompleteConfiguration();
    }
  }
  else if (line == "8")
  {
    if (loadExistingEEPROM())
    {
      printQRAndLabel();
    }
  }
  else if (line == "9")
  {
    actionVerifyIntegrity();
  }
  else if (line == "0")
  {
    actionFactoryWipe();
  }
  else
  {
    Serial.println("[ERROR] Invalid option. Enter 0-9.");
  }

  delay(100);
  printMenu();
}

void setup()
{
  Serial.begin(SERIAL_BAUD);
  delay(800);
  randomSeed(micros() ^ ESP.getCycleCount() ^ analogRead(A0));

  Serial.println();
  Serial.println("================================================");
  Serial.println("      FLOSYNC INTERACTIVE PROVISIONER v2.1      ");
  Serial.println("================================================");
  Serial.println("Board : LOLIN/WEMOS D1 mini (ESP8266)");
  Serial.println("Baud  : 115200 (Set Serial Monitor to Newline)");

  EEPROM.begin(FLOSYNC_EEPROM_SIZE);
  printMenu();
}

void loop()
{
  handleMenu();
  yield();
}
