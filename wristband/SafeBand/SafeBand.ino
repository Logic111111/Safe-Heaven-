// SafeBand: Bluetooth wristband for the Safe Heaven app.
// Board: any ESP32-C3 (ESP32-C3 SuperMini, Seeed XIAO ESP32C3, ...).
// Arduino core: "esp32" by Espressif Systems (written for 2.0.x and 3.x).
//
// Phone <-> band messages (Nordic UART service, one ASCII byte each):
//   band  -> phone  'S'  button held 2 s: send an SOS
//   phone -> band   'A'  route problem, look at your phone: 3 long buzzes
//                   'K'  SOS press received:                3 short buzzes
//                   'D'  SOS delivered to havens + contacts: 1 very long buzz

#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>

// ---- Change these to match your wiring ----
const int BUTTON_PIN = 5;          // external button: GPIO5 -> button -> GND (pin 4 on our first band was shorted to ground)
const int BOOT_BUTTON_PIN = 9;            // the board's own BOOT button works too, so it can be tested before anything is wired
const int MOTOR_PIN = 3;           // signal pin of a vibration motor MODULE (it has its own transistor)
const int LED_PIN = 8;             // on-board LED of the ESP32-C3 SuperMini; -1 if your board has none
const bool LED_ACTIVE_LOW = true;  // SuperMini LED lights when the pin is LOW
const unsigned long HOLD_MS = 2000;  // hold this long to send an SOS (stops accidental presses)

#define SERVICE_UUID "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
#define RX_UUID      "6e400002-b5a3-f393-e0a9-e50e24dcca9e"  // phone writes here
#define TX_UUID      "6e400003-b5a3-f393-e0a9-e50e24dcca9e"  // band notifies here

BLECharacteristic* tx = nullptr;
volatile bool connected = false;
volatile char command = 0;
bool buttonOk = true;  // false when the button pin reads pressed at power-on: a miswired button must never fire an SOS

void setOutputs(bool on) {
  digitalWrite(MOTOR_PIN, on ? HIGH : LOW);
  if (LED_PIN >= 0) digitalWrite(LED_PIN, (on != LED_ACTIVE_LOW) ? HIGH : LOW);
}

void buzz(int onMs, int offMs, int times) {
  for (int i = 0; i < times; i++) {
    setOutputs(true);
    delay(onMs);
    setOutputs(false);
    delay(offMs);
  }
}

// What is wired to the motor pin? Read it as an input with each internal pull resistor.
//   0/1 = nothing there (loose or wrong pin)   0/0 = a transistor input pulls it down (a motor module)
//   1/1 = something drives it high (a sensor output, not a motor module)
void probeMotorPin() {
  pinMode(MOTOR_PIN, INPUT_PULLDOWN); delay(10); int down = digitalRead(MOTOR_PIN);
  pinMode(MOTOR_PIN, INPUT_PULLUP);   delay(10); int up = digitalRead(MOTOR_PIN);
  pinMode(MOTOR_PIN, OUTPUT); digitalWrite(MOTOR_PIN, LOW);
  Serial.printf("SafeBand: probe pin %d: with pull-down %d, with pull-up %d\n", MOTOR_PIN, down, up);
}

// Finds where a wire really landed: lists every free pin that does not read like an empty pin.
// Skips the flash pins (11-17), USB (18, 19), the LED (8) and BOOT (9).
void scanPins() {
  const int pins[] = {0, 1, 2, 3, 4, 5, 6, 7, 10, 20, 21};
  for (int pin : pins) {
    pinMode(pin, INPUT_PULLDOWN); delay(10); int down = digitalRead(pin);
    pinMode(pin, INPUT_PULLUP);   delay(10); int up = digitalRead(pin);
    Serial.printf("SafeBand: scan pin %d: %d/%d%s\n", pin, down, up, (down == 0 && up == 1) ? "" : "  <-- something is connected");
  }
  pinMode(BUTTON_PIN, INPUT_PULLUP);
  pinMode(MOTOR_PIN, OUTPUT); digitalWrite(MOTOR_PIN, LOW);
}

// Is the button pin joined to the motor pin (a solder bridge)? It follows the motor pin if so.
void bridgeCheck() {
  pinMode(BUTTON_PIN, INPUT_PULLDOWN);
  digitalWrite(MOTOR_PIN, HIGH); delay(30); int high = digitalRead(BUTTON_PIN);
  digitalWrite(MOTOR_PIN, LOW);  delay(30); int low = digitalRead(BUTTON_PIN);
  pinMode(BUTTON_PIN, INPUT_PULLUP);
  Serial.printf("SafeBand: bridge check: button pin %d reads %d with motor pin HIGH, %d with it LOW%s\n", BUTTON_PIN, high, low,
                (high == 1 && low == 0) ? "  <-- button and motor pins are joined" : "");
}

class ServerEvents : public BLEServerCallbacks {
  void onConnect(BLEServer* server) override { connected = true; Serial.println("SafeBand: phone connected"); }
  void onDisconnect(BLEServer* server) override {
    connected = false;
    Serial.println("SafeBand: phone disconnected, advertising again");
    server->startAdvertising();  // findable again straight away
  }
};

class CommandEvents : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    auto value = c->getValue();  // std::string on core 2.x, String on core 3.x
    if (value.length() > 0) command = value[0];  // buzz in loop(), never inside the BLE callback
  }
};

void setup() {
  Serial.begin(115200);  // log over the USB cable (Serial Monitor at 115200)
  pinMode(BUTTON_PIN, INPUT_PULLUP);
  pinMode(BOOT_BUTTON_PIN, INPUT_PULLUP);
  pinMode(MOTOR_PIN, OUTPUT);
  if (LED_PIN >= 0) pinMode(LED_PIN, OUTPUT);
  setOutputs(false);

  BLEDevice::init("SafeBand");  // the app only pairs with devices named "SafeBand..."
  BLEServer* server = BLEDevice::createServer();
  server->setCallbacks(new ServerEvents());
  BLEService* service = server->createService(SERVICE_UUID);

  tx = service->createCharacteristic(TX_UUID, BLECharacteristic::PROPERTY_NOTIFY);
  tx->addDescriptor(new BLE2902());
  BLECharacteristic* rx = service->createCharacteristic(
      RX_UUID, BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  rx->setCallbacks(new CommandEvents());
  service->start();

  // Advertise the name only: a 128-bit UUID plus the name can overflow the 31-byte packet.
  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->setScanResponse(true);
  BLEDevice::startAdvertising();

  Serial.println("SafeBand: ready, advertising as SafeBand");
  // Self-check: a button that reads pressed at power-on is usually wired across the wrong pair of legs.
  if (digitalRead(BUTTON_PIN) == LOW) {
    buttonOk = false;
    Serial.printf("SafeBand: WARNING button pin %d reads pressed at start, so it is ignored. Wire the button on two diagonal legs.\n", BUTTON_PIN);
  }
  if (digitalRead(BOOT_BUTTON_PIN) == LOW) Serial.println("SafeBand: WARNING the BOOT button reads pressed at start");
  buzz(200, 0, 1);  // powered on
}

void loop() {
  // Bench test without the phone: type A, K or D in the Serial Monitor to play that buzz, P to probe the motor pin.
  while (Serial.available()) {
    char s = Serial.read();
    if (s == 'A' || s == 'K' || s == 'D') command = s;
    if (s == 'P') probeMotorPin();
    if (s == 'S') scanPins();
    if (s == 'B') bridgeCheck();
  }
  char c = command;
  if (c) {
    command = 0;
    Serial.printf("SafeBand: phone sent '%c'\n", c);
    if (c == 'A') buzz(700, 300, 3);
    else if (c == 'K') buzz(120, 120, 3);
    else if (c == 'D') buzz(1500, 0, 1);
  }

  static unsigned long pressedAt = 0;
  static bool sent = false;
  if ((buttonOk && digitalRead(BUTTON_PIN) == LOW) || digitalRead(BOOT_BUTTON_PIN) == LOW) {
    if (pressedAt == 0) pressedAt = millis();
    if (!sent && millis() - pressedAt >= HOLD_MS) {
      sent = true;
      if (connected) {
        uint8_t sos = 'S';
        tx->setValue(&sos, 1);
        tx->notify();  // the phone answers with 'K' (3 short buzzes)
        Serial.println("SafeBand: button held 2 s, SOS sent to the phone");
      } else {
        Serial.println("SafeBand: button held 2 s, but no phone is connected");
        buzz(80, 80, 6);  // not connected to the phone: fast stutter
      }
    }
  } else {
    pressedAt = 0;
    sent = false;
  }
  delay(20);
}
