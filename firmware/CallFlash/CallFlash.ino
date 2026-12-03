#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include <Adafruit_NeoPixel.h>
#include <WiFi.h>
#include <WebServer.h>
#include <ESPmDNS.h>
#include <Preferences.h>

#define LED_PIN   9  // XIAO D9 = GPIO9
#define LED_COUNT 60
#define FLASH_MS  400
#define IDLE_OFF_MS 60000UL
#define LAMP_LEVEL 100

#define SETUP_AP_SSID "CallFlash-Setup"
#define SETUP_AP_PASS "callflash"
#define SETUP_HTTP_PORT 80
#define CMD_HTTP_PORT 18271
#define MDNS_SERVICE_TYPE "callflash"
#define STA_CONNECT_TIMEOUT_MS 35000UL
#define STA_LOST_FALLBACK_MS 60000UL
#define STA_RETRY_INTERVAL_MS 10000UL
#define AP_STA_RETRY_INTERVAL_MS 30000UL
#define SETUP_SWITCH_DELAY_MS 600UL
#define NVS_NAMESPACE "callflash"

static const char* DEVICE_NAME = "CallFlash";
static const char* SVC_UUID = "0000fff0-0000-1000-8000-00805f9b34fb";
static const char* CHR_UUID = "0000fff1-0000-1000-8000-00805f9b34fb";

Adafruit_NeoPixel strip(LED_COUNT);
volatile bool flashing = false;
volatile bool pendingOff = false;
volatile bool forceStepNow = false;
volatile unsigned long lastCmdMs = 0;
volatile uint8_t colorStep = 0;
unsigned long lastStepMs = 0;

enum WifiState {
  WIFI_STATE_SETUP_AP,
  WIFI_STATE_CONNECTING_STA,
  WIFI_STATE_HOME_CONNECTED,
  WIFI_STATE_STA_RECONNECTING
};

WifiState wifiState = WIFI_STATE_SETUP_AP;
WebServer* httpServer = nullptr;
Preferences wifiPrefs;

char lampHostname[20] = "callflash-0000";
String savedSsid = "";
String savedPass = "";
bool hasCreds = false;
bool setupAllowStaRetry = false;
bool pendingStaSwitch = false;
unsigned long pendingStaSwitchStartMs = 0;
unsigned long wifiStateStartMs = 0;
unsigned long lastRetryMs = 0;

void setAll(uint8_t r, uint8_t g, uint8_t b) {
  for (int i = 0; i < LED_COUNT; i++) strip.setPixelColor(i, r, g, b);
  strip.show();
}

void startFlash() {
  lastCmdMs = millis();
  colorStep = 0;
  pendingOff = false;
  flashing = true;
  forceStepNow = true;
}

void stopFlash() {
  lastCmdMs = millis();
  flashing = false;
  colorStep = 0;
  forceStepNow = false;
  pendingOff = true;
}

void showFlashColor() {
  uint8_t step = colorStep;
  if (step == 0) setAll(LAMP_LEVEL, 0, 0);
  else if (step == 1) setAll(0, LAMP_LEVEL, 0);
  else setAll(0, 0, LAMP_LEVEL);
  colorStep = (step + 1) % 3;
}

class CmdCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    String v = c->getValue();
    if (v.isEmpty()) return;
    if ((uint8_t)v[0] == 0x01) {
      startFlash();
    } else if ((uint8_t)v[0] == 0x00) {
      stopFlash();
    }
  }
};

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer*) override { lastCmdMs = millis(); }
  void onDisconnect(BLEServer* s) override {
    stopFlash();
    s->getAdvertising()->start();
  }
};

void loadCredentials() {
  wifiPrefs.begin(NVS_NAMESPACE, true);
  savedSsid = wifiPrefs.getString("ssid", "");
  savedPass = wifiPrefs.getString("pass", "");
  wifiPrefs.end();
  hasCreds = savedSsid.length() > 0;
}

void saveCredentials(const String& ssid, const String& pass) {
  wifiPrefs.begin(NVS_NAMESPACE, false);
  wifiPrefs.putString("ssid", ssid);
  wifiPrefs.putString("pass", pass);
  wifiPrefs.end();
  savedSsid = ssid;
  savedPass = pass;
  hasCreds = savedSsid.length() > 0;
}

size_t skipWs(const String& s, size_t i) {
  while (i < s.length()) {
    char c = s[i];
    if (c == ' ' || c == '\t' || c == '\r' || c == '\n') i++;
    else break;
  }
  return i;
}

bool parseJsonString(const String& s, size_t& i, String& out) {
  if (i >= s.length() || s[i] != '"') return false;
  i++;
  out = "";
  while (i < s.length()) {
    char c = s[i++];
    if (c == '"') return true;
    if (c == '\\') {
      if (i >= s.length()) return false;
      char esc = s[i++];
      switch (esc) {
        case '"': out += '"'; break;
        case '\\': out += '\\'; break;
        case '/': out += '/'; break;
        case 'b': out += '\b'; break;
        case 'f': out += '\f'; break;
        case 'n': out += '\n'; break;
        case 'r': out += '\r'; break;
        case 't': out += '\t'; break;
        default: return false;
      }
    } else if ((uint8_t)c < 0x20) {
      return false;
    } else {
      out += c;
    }
  }
  return false;
}

bool skipJsonValue(const String& s, size_t& i) {
  i = skipWs(s, i);
  if (i >= s.length()) return false;
  char c = s[i];
  if (c == '"') {
    String dummy;
    return parseJsonString(s, i, dummy);
  }
  if (c == '{' || c == '[') {
    char open = c;
    char close = (c == '{') ? '}' : ']';
    int depth = 0;
    while (i < s.length()) {
      char ch = s[i];
      if (ch == '"') {
        String dummy;
        if (!parseJsonString(s, i, dummy)) return false;
        continue;
      }
      if (ch == open) depth++;
      else if (ch == close) {
        depth--;
        i++;
        if (depth == 0) return true;
        continue;
      }
      i++;
    }
    return false;
  }
  while (i < s.length()) {
    char ch = s[i];
    if (ch == ',' || ch == '}' || ch == ']' || ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
      return true;
    }
    i++;
  }
  return true;
}

bool parseWifiJson(const String& body, String& outSsid, String& outPass, String& outErr) {
  outSsid = "";
  outPass = "";
  bool gotSsid = false;
  bool gotPass = false;

  size_t i = skipWs(body, 0);
  if (i >= body.length() || body[i] != '{') {
    outErr = "invalid_json";
    return false;
  }
  i++;
  i = skipWs(body, i);
  if (i < body.length() && body[i] == '}') {
    outErr = "missing_ssid";
    return false;
  }

  while (i < body.length()) {
    i = skipWs(body, i);
    String key;
    if (!parseJsonString(body, i, key)) {
      outErr = "invalid_json";
      return false;
    }
    i = skipWs(body, i);
    if (i >= body.length() || body[i] != ':') {
      outErr = "invalid_json";
      return false;
    }
    i++;
    i = skipWs(body, i);

    if (key == "ssid") {
      if (!parseJsonString(body, i, outSsid)) {
        outErr = "invalid_json";
        return false;
      }
      gotSsid = true;
    } else if (key == "password") {
      if (!parseJsonString(body, i, outPass)) {
        outErr = "invalid_json";
        return false;
      }
      gotPass = true;
    } else {
      if (!skipJsonValue(body, i)) {
        outErr = "invalid_json";
        return false;
      }
    }

    i = skipWs(body, i);
    if (i >= body.length()) {
      outErr = "invalid_json";
      return false;
    }
    if (body[i] == ',') {
      i++;
      continue;
    }
    if (body[i] == '}') {
      i++;
      break;
    }
    outErr = "invalid_json";
    return false;
  }

  i = skipWs(body, i);
  if (i != body.length()) {
    outErr = "invalid_json";
    return false;
  }
  if (!gotSsid || outSsid.length() == 0) {
    outErr = "missing_ssid";
    return false;
  }
  if (outSsid.length() > 32) {
    outErr = "ssid_too_long";
    return false;
  }
  if (gotPass && outPass.length() > 63) {
    outErr = "password_too_long";
    return false;
  }
  return true;
}

void stopHttpServer() {
  if (httpServer != nullptr) {
    httpServer->stop();
    delete httpServer;
    httpServer = nullptr;
  }
}

void enterConnectingSta();
void enterHomeConnected();
void enterStaReconnecting();

void enterSetupAp(bool allowStaRetry) {
  stopHttpServer();
  MDNS.end();
  pendingStaSwitch = false;
  setupAllowStaRetry = allowStaRetry && hasCreds;

  WiFi.disconnect(false, false);
  WiFi.mode(setupAllowStaRetry ? WIFI_AP_STA : WIFI_AP);
  WiFi.softAPConfig(IPAddress(192, 168, 4, 1), IPAddress(192, 168, 4, 1), IPAddress(255, 255, 255, 0));
  WiFi.softAP(SETUP_AP_SSID, SETUP_AP_PASS);
  if (setupAllowStaRetry) {
    WiFi.setHostname(lampHostname);
    WiFi.begin(savedSsid.c_str(), savedPass.c_str());
  }

  httpServer = new WebServer(SETUP_HTTP_PORT);
  httpServer->on("/status", HTTP_GET, []() {
    String json = String("{\"mode\":\"setup\",\"hostname\":\"") + lampHostname + "\"}";
    httpServer->send(200, "application/json", json);
  });
  httpServer->on("/wifi", HTTP_POST, []() {
    String body = httpServer->arg("plain");
    String ssid, pass, err;
    if (!parseWifiJson(body, ssid, pass, err)) {
      String errJson = String("{\"ok\":false,\"error\":\"") + err + "\"}";
      httpServer->send(400, "application/json", errJson);
      return;
    }
    saveCredentials(ssid, pass);
    Serial.print("WiFi credentials saved for SSID: ");
    Serial.println(savedSsid);
    String okJson = String("{\"ok\":true,\"hostname\":\"") + lampHostname + "\"}";
    httpServer->send(200, "application/json", okJson);
    pendingStaSwitch = true;
    pendingStaSwitchStartMs = millis();
  });
  httpServer->onNotFound([]() {
    httpServer->send(404, "application/json", "{\"ok\":false,\"error\":\"not_found\"}");
  });
  httpServer->begin();

  wifiState = WIFI_STATE_SETUP_AP;
  wifiStateStartMs = millis();
  lastRetryMs = millis();
  Serial.print("Setup AP ready: ");
  Serial.print(SETUP_AP_SSID);
  Serial.print(" hostname=");
  Serial.println(lampHostname);
}

void enterConnectingSta() {
  stopHttpServer();
  MDNS.end();
  pendingStaSwitch = false;
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.setHostname(lampHostname);
  WiFi.begin(savedSsid.c_str(), savedPass.c_str());

  wifiState = WIFI_STATE_CONNECTING_STA;
  wifiStateStartMs = millis();
  lastRetryMs = millis();
  Serial.print("Connecting to home WiFi SSID: ");
  Serial.println(savedSsid);
}

void enterHomeConnected() {
  stopHttpServer();
  pendingStaSwitch = false;
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);

  MDNS.end();
  if (MDNS.begin(lampHostname)) {
    MDNS.addService(MDNS_SERVICE_TYPE, "tcp", CMD_HTTP_PORT);
    MDNS.addServiceTxt(MDNS_SERVICE_TYPE, "tcp", "name", DEVICE_NAME);
    MDNS.addServiceTxt(MDNS_SERVICE_TYPE, "tcp", "host", lampHostname);
  } else {
    Serial.println("mDNS start failed");
  }

  httpServer = new WebServer(CMD_HTTP_PORT);
  httpServer->on("/status", HTTP_GET, []() {
    String json = String("{\"name\":\"") + lampHostname + "\",\"flashing\":" + (flashing ? "true" : "false") + "}";
    httpServer->send(200, "application/json", json);
  });
  httpServer->on("/flash", HTTP_POST, []() {
    startFlash();
    httpServer->send(200, "application/json", "{\"ok\":true}");
  });
  httpServer->on("/stop", HTTP_POST, []() {
    stopFlash();
    httpServer->send(200, "application/json", "{\"ok\":true}");
  });
  httpServer->onNotFound([]() {
    httpServer->send(404, "application/json", "{\"ok\":false,\"error\":\"not_found\"}");
  });
  httpServer->begin();

  wifiState = WIFI_STATE_HOME_CONNECTED;
  wifiStateStartMs = millis();
  lastRetryMs = millis();
  Serial.print("Home WiFi connected: ");
  Serial.print(WiFi.localIP());
  Serial.print(" host=");
  Serial.println(lampHostname);
}

void enterStaReconnecting() {
  stopHttpServer();
  MDNS.end();
  WiFi.reconnect();

  wifiState = WIFI_STATE_STA_RECONNECTING;
  wifiStateStartMs = millis();
  lastRetryMs = millis();
  Serial.println("Home WiFi lost; retrying STA");
}

void tickWifi() {
  if (httpServer != nullptr) {
    httpServer->handleClient();
  }

  unsigned long now = millis();
  switch (wifiState) {
    case WIFI_STATE_SETUP_AP:
      if (pendingStaSwitch && (now - pendingStaSwitchStartMs >= SETUP_SWITCH_DELAY_MS)) {
        enterConnectingSta();
        return;
      }
      if (setupAllowStaRetry && hasCreds) {
        if (WiFi.status() == WL_CONNECTED) {
          enterHomeConnected();
          return;
        }
        if (WiFi.softAPgetStationNum() == 0 && (now - lastRetryMs >= AP_STA_RETRY_INTERVAL_MS)) {
          lastRetryMs = now;
          WiFi.begin(savedSsid.c_str(), savedPass.c_str());
        }
      }
      break;

    case WIFI_STATE_CONNECTING_STA:
      if (WiFi.status() == WL_CONNECTED) {
        enterHomeConnected();
        return;
      }
      if (now - wifiStateStartMs >= STA_CONNECT_TIMEOUT_MS) {
        Serial.println("Home WiFi connect timeout; returning to setup AP");
        enterSetupAp(true);
      }
      break;

    case WIFI_STATE_HOME_CONNECTED:
      if (WiFi.status() != WL_CONNECTED) {
        enterStaReconnecting();
      }
      break;

    case WIFI_STATE_STA_RECONNECTING:
      if (WiFi.status() == WL_CONNECTED) {
        enterHomeConnected();
        return;
      }
      if (now - lastRetryMs >= STA_RETRY_INTERVAL_MS) {
        lastRetryMs = now;
        WiFi.reconnect();
      }
      if (now - wifiStateStartMs >= STA_LOST_FALLBACK_MS) {
        Serial.println("Home WiFi reconnect timeout; starting setup AP");
        enterSetupAp(true);
      }
      break;
  }
}

void setup() {
  Serial.begin(115200);

  strip.begin();
  strip.setPin(LED_PIN);
  setAll(0, 80, 0);

  BLEDevice::init(DEVICE_NAME);
  BLEServer* server = BLEDevice::createServer();
  server->setCallbacks(new ServerCallbacks());
  BLEService* svc = server->createService(SVC_UUID);
  BLECharacteristic* chr = svc->createCharacteristic(
      CHR_UUID,
      BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  chr->setCallbacks(new CmdCallbacks());
  svc->start();
  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(SVC_UUID);
  adv->setScanResponse(true);
  adv->start();
  lastCmdMs = millis();

  WiFi.mode(WIFI_STA);
  uint8_t mac[6] = {0};
  WiFi.macAddress(mac);
  snprintf(lampHostname, sizeof(lampHostname), "callflash-%02x%02x", mac[4], mac[5]);

  loadCredentials();
  if (hasCreds) {
    enterConnectingSta();
  } else {
    enterSetupAp(false);
  }
}

void loop() {
  tickWifi();

  unsigned long now = millis();
  if (flashing) {
    if (now - lastCmdMs > IDLE_OFF_MS) {
      stopFlash();
    } else if (forceStepNow || (now - lastStepMs >= FLASH_MS)) {
      forceStepNow = false;
      lastStepMs = now;
      showFlashColor();
    }
  }
  if (pendingOff) {
    pendingOff = false;
    setAll(0, 0, 0);
  }

  delay(2);
}
