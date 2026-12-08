# SafeBand wristband

A small Bluetooth band that works **with her phone**:

- **Buzzes** (3 long) when Trip Guard on the phone sees a wrong route, a long stop or a late arrival.
- **Hold the button for 2 seconds** to send a Safe Community SOS, even with the phone locked in a bag.
  The band answers with 3 short buzzes (phone got it), then 1 very long buzz (SOS delivered).

The phone does the GPS, route checking and internet. The band only needs Bluetooth, a button and a motor.

## Parts (about $8 to $12)

| Part | Notes |
|---|---|
| ESP32-C3 board | **ESP32-C3 SuperMini** (smallest, cheapest) or **Seeed XIAO ESP32C3** (has a battery charger built in) |
| Vibration motor **module** | The small board with a coin motor + transistor. Do not wire a bare motor straight to a pin. |
| Push button | Any small tactile button. For a first test you can use the board's own BOOT button. |
| 3.7 V LiPo, 300 to 500 mAh | Plus a **TP4056 USB charger module with protection** if you use the SuperMini. |
| Strap / case | Watch strap with velcro, or a 3D-printed case. |

## Wiring

ESP32-C3 SuperMini:

```
Motor module  VCC -> 3V3     GND -> GND     IN -> GPIO3
Button        one leg -> GPIO5, the diagonally opposite leg -> GND
LiPo          -> TP4056 B+ / B-
TP4056        OUT+ -> 5V,  OUT- -> GND
```

- Use two **diagonal** legs of a 4-leg button: two of its legs are always joined inside, and wiring those reads
  as a button held down forever. The firmware ignores the button pin if it reads pressed at power-on and says so in the log.
- The board's own **BOOT** button always works as the SOS button too, so you can test before wiring anything.
- No battery? Power the band from a power bank or laptop through its USB-C port and leave the 5V pin unconnected.
  Some power banks switch off after about 30 s at such a small load; test yours for a few minutes.

Seeed XIAO ESP32C3: motor IN -> D1 (GPIO3), button -> D3 (GPIO5) and GND, battery on the BAT+/BAT- pads
underneath. It has no user LED, so set `LED_PIN = -1`.

Pins are at the top of [SafeBand/SafeBand.ino](SafeBand/SafeBand.ino). Change them there if you wire differently.

## Flash the firmware (Arduino IDE 2)

1. Install Arduino IDE 2 from arduino.cc.
2. **File > Preferences > Additional boards manager URLs**: `https://espressif.github.io/arduino-esp32/package_esp32_index.json`
3. **Tools > Board > Boards Manager**: install **esp32 by Espressif Systems, version 3.3.13**. Not 4.x: version 4.0
   replaced the Bluetooth library and this sketch does not build on it.
4. Open `wristband/SafeBand/SafeBand.ino`.
5. **Tools > Board**: *ESP32C3 Dev Module* (SuperMini) or *XIAO_ESP32C3*. **Tools > USB CDC On Boot**: *Enabled*.
   **Tools > Port**: the COM port that appears when you plug the board in.
6. Click **Upload**. If it can't connect: hold BOOT, tap RESET, let go of BOOT, then upload again.
7. After upload the band gives one buzz (or the LED flashes once).

Built and run on an ESP32-C3 SuperMini with core 3.3.13. **Tools > Serial Monitor** at 115200 shows what the band is
doing: `ready, advertising as SafeBand`, `phone connected`, `button held 2 s, SOS sent to the phone`, and what the phone sent.

Bench tests without the phone (type in the Serial Monitor):

| Key | What it does |
|---|---|
| `A`, `K`, `D` | Plays that buzz pattern (route alert, SOS received, SOS delivered) |
| `P` | Probes the motor pin: `0/0` = motor module connected, `0/1` = nothing on the pin |
| `S` | Lists every free pin that has something wired to it (finds a wire on the wrong pin) |
| `B` | Checks the button pin is not joined to the motor pin |

## Test it, step by step

**0. No hardware yet:** in the app, **Settings > Demo Mode** on. The Wristband card on Home now has
**Demo: simulate wristband SOS press**, which runs exactly what a real band press runs.

**1. Board only (LED stands in for the motor, BOOT button is the SOS button):**
1. Phone: Bluetooth on. Home > **Wristband > Pair wristband** > pick **SafeBand** in the system dialog.
2. The card shows **Connected and ready**.
3. **Test buzz**: LED flashes 3 long.
4. Hold BOOT for 2 s: LED flashes 3 short, the Safe Community card shows *Sending SOS...*, then the LED stays on
   for 1.5 s once it says *SOS sent*. Press **I'm safe now** to end it.
5. Lock the phone and put it away, then hold the button again: the SOS still starts.
6. Trip Guard: Settings > Route Replay on, scenario *Veers off route*, 10x. Start a trip. When the
   "Are you OK?" check appears, the band buzzes 3 long.
7. Range: walk away or unplug the band. The card shows *Searching...*, and it reconnects by itself when back.

**2. Full band:** same steps with the motor and battery wired in.

## Before the final

- Phone: **Settings > Apps > Safe Heaven > Battery > Unrestricted**, or some phones kill the band link.
- Charge the band fully. This firmware never sleeps, so expect a few hours per charge on 300 to 500 mAh.
- Rehearse with the real phone and band in the venue. Keep the demo "simulate" button as a backup.

## Known limits

- Range is about 10 m. Out of range, the band can't reach the phone (fast 6-buzz stutter when you press).
- The link is not encrypted. The app only talks to the band it paired with, but a production band should bond with a PIN.
- No deep sleep yet. A production band would use an nRF52840 or ESP32-C3 light sleep for days of battery.
